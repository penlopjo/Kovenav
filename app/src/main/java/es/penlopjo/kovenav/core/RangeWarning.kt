package es.penlopjo.kovenav.core

/**
 * Todo T1.3: **aviso de autonomía y repostaje**. La moto es una 800X de **gasolina**: el aviso
 * dice si la autonomía no llega al destino (con reserva), o si el tanque está casi vacío (sin
 * ruta). La fuente es `KoveState.bike` (`endurance`, km; `Telemetry.rangeOf`), y los **litros**
 * (`remaining_oil`) llegan **siempre a 0** en la cabecera real: **no se usan**.
 *
 * Todo lo de este fichero es **puro** (sin Android) para que la prueba JVM camine la regla, la
 * histéresis y las lecturas viejas (`RangeWarningTest`). El muestreo (la posición y la ruta que
 * entran por [RouteLine.progress]), la voz ([RideAlerter]) y las líneas de log viven en
 * [RangeWatcher]; el banner de móvil y el de la TFT pintan el mismo [Status] (norma dura 3: una
 * fuente y una mesa, las dos superficies leen el mismo Flow).
 *
 * La regla del rider (Todo T1.3):
 * - **con ruta**, avisa si `km restantes > autonomía - reserva` (falta más de lo que la autonomía
 *   deja después de guardar la reserva);
 * - **sin ruta**, avisa si `autonomía <= reserva` (tanque casi vacío, rodando o parado);
 * - **con histéresis**: una vez encendido, el aviso sigue encendido hasta recuperar
 *   [HYSTERESIS_KM] de margen — el rider no quiere ver el banner parpadear en el borde;
 * - **lecturas viejas se descartan**: una lectura de autonomía más vieja que [MAX_READING_AGE_MS]
 *   (la moto apagada horas) no predice nada: estado [State.NO_DATA], y el aviso encendido se cae.
 */
object RangeWarning {

    /** La reserva por defecto, en km: lo que el rider quiere guardar siempre (ajustable en
     *  Ajustes cuando llegue su fila; hoy es la constante de la regla). */
    const val DEFAULT_RESERVE_KM = 30.0

    /** La histéresis, en km: encendido el aviso, se cae sólo cuando el margen recupera esto. */
    const val HYSTERESIS_KM = 5.0

    /** Una lectura de autonomía más vieja que esto se descarta: la moto apagada no predice el
     *  repostaje de nadie. (La cabecera llega mientras se rueda; 10 minutos es el borde entre
     *  «parado en un semáforo» y «la moto lleva horas parada».) */
    const val MAX_READING_AGE_MS = 10 * 60 * 1000L

    /** El estado del avisador: sin dato vigente, tranquilo, o aviso encendido. */
    enum class State { NO_DATA, OK, WARN }

    /** Lo que pintan el banner de móvil y el de la TFT (norma dura 3: una mesa, dos superficies).
     *  [rangeKm] es la autonomía de la lectura vigente (null = sin dato); [remainingKm] los km de
     *  ruta que faltan (null = sin ruta); [reserveKm] la reserva con la que se calculó. */
    data class Status(
        val state: State,
        val rangeKm: Double?,
        val remainingKm: Double?,
        val reserveKm: Double = DEFAULT_RESERVE_KM,
    )

    /**
     * La regla pura, con su histéresis. [wasWarning] es el estado encendido/caído de la evaluación
     * anterior (lo guarda [RangeWatcher], no esta función: pura es). Devuelve el estado **nuevo**:
     *
     * - sin lectura vigente (nunca llegó la cabecera, o la lectura es vieja) → [State.NO_DATA], y
     *   el aviso encendido se cae: la moto apagada no es un viaje corto que avise;
     * - con ruta → avisa si `remainingKm > rangeKm - reserveKm`; encendido, se cae sólo si
     *   `remainingKm < rangeKm - reserveKm - HYSTERESIS_KM`;
     * - sin ruta → avisa si `rangeKm <= reserveKm`; encendido, se cae sólo si
     *   `rangeKm > reserveKm + HYSTERESIS_KM`.
     */
    fun evaluate(
        rangeKm: Double?,
        readingAgeMs: Long,
        remainingKm: Double?,
        reserveKm: Double = DEFAULT_RESERVE_KM,
        wasWarning: Boolean,
    ): State {
        if (rangeKm == null || readingAgeMs > MAX_READING_AGE_MS) return State.NO_DATA
        val warn = if (remainingKm != null) {
            // Con ruta: falta más de lo que la autonomía deja después de la reserva.
            remainingKm > rangeKm - reserveKm
        } else {
            // Sin ruta: el tanque está en (o bajo) la reserva.
            rangeKm <= reserveKm
        }
        if (warn) return State.WARN
        // Histéresis: encendido, sigue encendido hasta recuperar HYSTERESIS_KM de margen.
        if (wasWarning) {
            val recovered = if (remainingKm != null) {
                remainingKm < rangeKm - reserveKm - HYSTERESIS_KM
            } else {
                rangeKm > reserveKm + HYSTERESIS_KM
            }
            return if (recovered) State.OK else State.WARN
        }
        return State.OK
    }

    /** El texto del banner, en las palabras que lee el rider (norma dura 5: lo que se pinta se
     *  puede comprobar en campo). Null si no hay nada que pintar: el banner es **aviso**, no una
     *  segunda tarjeta de telemetría — la autonomía y los litros ya se leen en la carta. */
    fun bannerText(status: Status): String? {
        if (status.state != State.WARN) return null
        val range = status.rangeKm ?: return null
        return if (status.remainingKm != null) {
            "Repostaje: faltan ${Telemetry.rangeLabel(status.remainingKm)} y la autonomía " +
                "(${Telemetry.rangeLabel(range)}) no llega con ${Telemetry.rangeLabel(status.reserveKm)} de reserva"
        } else {
            "Repostaje: autonomía ${Telemetry.rangeLabel(range)}, reserva " +
                "${Telemetry.rangeLabel(status.reserveKm)}"
        }
    }

    /** La frase de voz (la dice [RideAlerter], detrás de la voz de giro del SDK): más corta que
     *  el banner, porque se oye con el viento y los guantes puestos. Null si no hay aviso. */
    fun voiceText(status: Status): String? {
        if (status.state != State.WARN) return null
        val range = status.rangeKm ?: return null
        return if (status.remainingKm != null) {
            "Aviso de repostaje: la autonomía no llega al destino. Quedan ${Telemetry.rangeLabel(range)}"
        } else {
            "Aviso de repostaje: tanque bajo. Autonomía ${Telemetry.rangeLabel(range)}"
        }
    }
}