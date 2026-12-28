package es.penlopjo.kovenav.core

import kotlin.math.abs

/**
 * Todo T2.2: la máquina de estados **pura** de la detección de caída. Sin
 * Android (se testea en JVM, como [TripMeter] o [WaypointBearing]): la
 * pegamento —acelerómetro, cuenta atrás, SMS— vive en `ride/SosService.kt`
 * (paso 2) y alimenta esta máquina con [Sample].
 *
 * La secuencia que sube la alarma:
 *
 * 1. **Impacto fuerte** ([Sample.accelG] por encima del umbral).
 * 2. La bici **parada**: velocidad < [Config.stoppedKmh] (5 km/h). Si va
 *    rápida, es un bache o una frenada y la máquina sigue en [State.IDLE].
 * 3. **30 s sin movimiento ni sacudidas**: cualquier muestra con velocidad >=
 *    umbral cancela la sospecha y vuelve a IDLE (el rider recogió el móvil, se
 *    subió a la bici, o fue un falso positivo). Y la ventana **se reinicia** con
 *    cada muestra fuera de la banda de quietud (|acel − 1 g| > [Config.quietBandG]):
 *    una caída deja el móvil quieto en el suelo, mientras que manipularlo en la
 *    mano lo sacude sin parar — el campo 2026-12-28 subió la alarma con el
 *    teléfono en la mano y la bici parada porque la regla sólo miraba la
 *    velocidad GPS, que parada es 0 también en la mano.
 * 4. **Cambio de orientación**: la inclinación supera [Config.orientationDeg]
 *    en algún momento de la ventana (el móvil cayó, la bici se volcó). Sin
 *    ese cambio, 30 s parado **no** suben la alarma (la bici aparada no es
 *    una caída).
 *
 * La sensibilidad se ajusta con [Config.sensitivity]: > 1 baja el umbral de
 * impacto (más sensible), < 1 lo sube (menos sensible). Los demás umbrales
 * ([Config.impactG], [Config.stoppedKmh], [Config.stillMs],
 * [Config.orientationDeg]) también son configurables.
 *
 * **No es un dispositivo certificado** (Todo T2.2): es una ayuda, y la
 * pantalla de ajustes tiene que decirlo.
 */
class FallDetector(private val config: Config = Config()) {

    /** Umbrales ajustables. Los defaults son los de la spec de Todo T2.2. */
    data class Config(
        /** Aceleración (en *g*, 1.0 = gravedad) que cuenta como impacto fuerte. */
        val impactG: Double = 2.5,
        /** Velocidad (km/h) por debajo de la cual la bici cuenta como parada. */
        val stoppedKmh: Double = 5.0,
        /** Ventana desospecha: milisegundos sin movimiento hasta la alarma. */
        val stillMs: Long = 30_000L,
        /** Inclinación (grados) que cuenta como cambio de orientación. */
        val orientationDeg: Double = 45.0,
        /** Multiplicador de sensibilidad: > 1 baja el umbral de impacto. */
        val sensitivity: Double = 1.0,
        /** Banda de quietud del acelerómetro (en *g* alrededor de 1.0): una muestra fuera de
         *  ella reinicia la ventana de 30 s (manipular el teléfono sacude; una caída deja el
         *  móvil quieto). Campo 2026-12-28: falso positivo con el teléfono en la mano. */
        val quietBandG: Double = 0.25,
    ) {
        init {
            require(impactG > 0.0) { "impactG tiene que ser > 0" }
            require(stoppedKmh >= 0.0) { "stoppedKmh no puede ser negativa" }
            require(stillMs > 0L) { "stillMs tiene que ser > 0" }
            require(orientationDeg > 0.0) { "orientationDeg tiene que ser > 0" }
            require(sensitivity > 0.0) { "sensitivity tiene que ser > 0" }
            require(quietBandG > 0.0) { "quietBandG tiene que ser > 0" }
        }
    }

    /** Los tres estados de la máquina. */
    enum class State {
        /** Monitorizando: sólo un impacto fuerte con la bici parada abre la ventana. */
        IDLE,

        /** Impacto con la bici parada: 30 s sin movimiento + cambio de orientación → [ALARM]. */
        SUSPECT,

        /** Caída confirmada: [SosService] corre la cuenta atrás y, sin cancelar, envía el SMS. */
        ALARM,
    }

    /** Una lectura de los sensores. `tMs` es el tiempo monotónico del watcher (ms). */
    data class Sample(
        val tMs: Long,
        /** Magnitud del acelerómetro en *g* (1.0 = gravedad); el impacto es un pico por encima. */
        val accelG: Double,
        /** Velocidad en km/h (GPS o cabecera de la Kove). */
        val speedKmh: Double,
        /** Inclinación actual del móvil en grados (0 = la del soporte; una caída la cambia). */
        val tiltDeg: Double,
    )

    /** El estado actual; [update] lo avanza y [cancel] lo devuelve a [State.IDLE]. */
    var state: State = State.IDLE
        private set

    private var suspectSinceMs = -1L
    private var orientationLatched = false

    /** Umbral de impacto efectivo: `impactG / sensitivity` (más sensibilidad, umbral más bajo). */
    private val impactThresholdG: Double
        get() = config.impactG / config.sensitivity

    /**
     * Avanza la máquina con una muestra y devuelve el estado resultante.
     *
     * En [State.IDLE] sólo un impacto fuerte **con la bici parada** abre la
     * ventana ([State.SUSPECT]); un impacto en marcha es un bache y se ignora.
     * En [State.SUSPECT], cualquier movimiento cancela; el cambio de orientación
     * se **encierra** (latch) en cuanto se supera [Config.orientationDeg]; cada muestra fuera
     * de la banda de quietud reinicia la ventana (sacudir el móvil no deja que avance); y si
     * transcurren [Config.stillMs] sin movimiento **y** hay orientación encerrada, sube
     * [State.ALARM]. En [State.ALARM] la máquina se queda hasta [cancel] (la cuenta atrás y el
     * SMS los corre [SosService]).
     */
    fun update(sample: Sample): State {
        return when (state) {
            State.IDLE -> {
                if (sample.accelG > impactThresholdG && sample.speedKmh < config.stoppedKmh) {
                    state = State.SUSPECT
                    suspectSinceMs = sample.tMs
                    orientationLatched = sample.tiltDeg >= config.orientationDeg
                }
                state
            }

            State.SUSPECT -> {
                if (sample.speedKmh >= config.stoppedKmh) {
                    // El rider se movió: no fue una caída (recogió el móvil, se subió, o fue un bache).
                    cancel()
                } else {
                    // Sacudir el teléfono reinicia la ventana: la regla del campo 2026-12-28
                    // (manipular el teléfono con la bici parada abría la alarma).
                    if (abs(sample.accelG - 1.0) > config.quietBandG) suspectSinceMs = sample.tMs
                    if (sample.tiltDeg >= config.orientationDeg) orientationLatched = true
                    if (sample.tMs - suspectSinceMs >= config.stillMs && orientationLatched) {
                        state = State.ALARM
                    }
                }
                state
            }

            State.ALARM -> state // se queda hasta cancel(); SosService actúa fuera de esta máquina
        }
    }

    /** Cancela la sospecha o la alarma y vuelve a monitorizar (lo llama el botón Cancelar). */
    fun cancel() {
        state = State.IDLE
        suspectSinceMs = -1L
        orientationLatched = false
    }
}