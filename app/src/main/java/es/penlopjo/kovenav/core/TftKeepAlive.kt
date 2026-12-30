package es.penlopjo.kovenav.core

/**
 * El pintado de la TFT solo compone frame cuando algo cambió (la cámara se movió, el panel
 * invalidó, las teselas llegaron): una pantalla parada no paga bitmap ni encoder. El coste está
 * claro; el riesgo no: **la imagen de la moto sólo vive mientras el stream no se queda muda**. Con
 * el teléfono quieto y la pantalla apagada (la actividad del mapa en pausa, el temblor del GPS por
 * debajo del umbral de cambio) el latido no compone nada y el cuadro de la TFT puede perderse
 * (rider 2026-12-30: «si apago el móvil, la línea deja de pintarse»).
 *
 * La regla es una comparación de relojes, pura y con test JVM: pasa [QUIET_MS] desde el último
 * frame pintado con el pintado vivo, el latido reenvía el cuadro aunque nada haya cambiado. El
 * coste pagado es una composición cada [QUIET_MS] en reposo (medido: ~30 ms de panel); lo que se
 * ahorra es una pantalla de la moto sin carta.
 */
object TftKeepAlive {

    /** Silencio tolerado antes de reenviar el mismo cuadro: por debajo del intervalo de clave del
     *  códec (5 s) para que nunca compita con un refresco real. */
    const val QUIET_MS = 4_000L

    /** `true` cuando el último frame pintado es más viejo que [QUIET_MS]: toca reenviar. */
    fun due(lastPaintedAtMs: Long, nowMs: Long, quietMs: Long = QUIET_MS): Boolean =
        nowMs - lastPaintedAtMs >= quietMs
}