package es.penlopjo.kovenav.core

/**
 * Todo T2.1: **parciales A/B** — los kilómetros recorridos desde el último reinicio de cada
 * parcial, como los cuentakilómetros de viaje A/B de una moto. **A y B acumulan lo mismo** (cada
 * uno desde su propio reinicio): reiniciar A pone `kmA` a 0 y B sigue corriendo.
 *
 * **La fuente es `bike.trip`** (el subtotal de viaje de la cabecera, msg_id 10 item 2, en décimas
 * de km — [Telemetry.bikeKm] es la única puerta de su unidad); **si no lo hay, el GPS filtrado por
 * precisión**. Un mismo tramo **no mezcla fuentes**: si la fuente cambia, la base de cabecera se
 * descarta y la próxima lectura fija la base nueva, para no sumar un salto de GPS a un delta de
 * cabecera (o al revés). Se **ignoran** el `-1` (la cabecera no mandó el campo), el `0`
 * (sospechoso) y los **saltos hacia atrás** (la cabecera reiniciada: un parcial no puede perder
 * kilómetros).
 *
 * **Puro y testeable**: el muestreo (la posición, el latido, la persistencia en prefs) vive en el
 * watcher/store que lo alimenta; aquí sólo hay aritmética de parciales. [restore] devuelve los
 * parciales guardados y descarta la base, para que reabrir la app no sume un delta espurio.
 */

/** La fuente con la que un tramo está acumulando: cabecera (`BIKE`) o GPS (`GPS`). */
enum class TripSource { BIKE, GPS }

class TripMeter {

    /** Kilómetros desde el último reinicio de cada parcial. */
    var kmA: Double = 0.0
        private set
    var kmB: Double = 0.0
        private set

    /** La fuente del tramo corriente (null = todavía sin dato). La leen las filas y el log. */
    var source: TripSource? = null
        private set

    /** El último `bike.trip` en km, para el delta. `NaN` = sin base (fija base en la próxima). */
    private var lastBikeTripKm: Double = Double.NaN

    /**
     * Una lectura. [bikeTripRaw] es `bike.trip` crudo (`-1` = sin dato); [gpsStepKm] es la
     * distancia **desde el fix anterior** (null = sin fix) y [gpsAccurate] si ese fix tiene
     * precisión suficiente (los fixes imprecisos se filtran aquí, no aquí dentro: los filtra quien
     * mide el paso). Si la cabecera trae dato, manda; si no, el GPS preciso; si no, no acumula.
     */
    fun update(bikeTripRaw: Int, gpsStepKm: Double? = null, gpsAccurate: Boolean = false) {
        val reading: TripSource = when {
            bikeTripRaw > 0 -> TripSource.BIKE
            gpsStepKm != null && gpsAccurate -> TripSource.GPS
            else -> return // sin dato: ignora -1, 0 y los fixes imprecisos (no acumula)
        }
        if (source != reading) {
            // Cambio de fuente: tramo nuevo. La base de cabecera se descarta para no sumar un delta
            // espurio (el valor de cabecera al cambiar no es comparable con el del tramo viejo).
            source = reading
            lastBikeTripKm = Double.NaN
        }
        when (reading) {
            TripSource.BIKE -> {
                val km = Telemetry.bikeKm(bikeTripRaw)
                if (lastBikeTripKm.isNaN()) {
                    lastBikeTripKm = km // primera lectura de la fuente: sólo base, sin delta
                } else {
                    val delta = km - lastBikeTripKm
                    if (delta > 0.0) { // ignora saltos hacia atrás (delta <= 0)
                        kmA += delta
                        kmB += delta
                    }
                    lastBikeTripKm = km
                }
            }
            TripSource.GPS -> {
                val step = gpsStepKm ?: 0.0
                if (step > 0.0) {
                    kmA += step
                    kmB += step
                }
            }
        }
    }

    /** Reinicia el parcial A; B sigue corriendo (y la base, que no depende del parcial). */
    fun resetA() {
        kmA = 0.0
    }

    /** Reinicia el parcial B; A sigue corriendo. */
    fun resetB() {
        kmB = 0.0
    }

    /** Reinicia los dos parciales (la puerta de Ajustes reinicia A y B a la vez). */
    fun resetAll() {
        kmA = 0.0
        kmB = 0.0
    }

    /**
     * Restaura unos parciales guardados (persistencia). Descarta la base de cabecera: la próxima
     * lectura fija la base y **no** suma un delta espurio por el hueco de la app cerrada.
     */
    fun restore(kmA: Double, kmB: Double) {
        this.kmA = kmA
        this.kmB = kmB
        source = null
        lastBikeTripKm = Double.NaN
    }
}
