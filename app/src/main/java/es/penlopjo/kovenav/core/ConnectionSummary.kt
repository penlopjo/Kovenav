package es.penlopjo.kovenav.core

/**
 * **Una línea que lo cuenta todo: BLE, WiFi y Android Auto.** El diagnóstico de campo hoy obliga a
 * grepear `BLE:`, `wifi` y `AA` por separado para saber si el manillar, el hotspot y la sesión van
 * vivos; esta puerta publica las tres en una sola línea en cada cambio de estado (norma dura 5: una
 * línea por cambio, en las palabras que el rider lee). Sólo lectura de [KoveState]: no decide nada.
 */
internal fun publishConnectionSummary() {
    val ble = if (KoveState.bleConnected.value) "BLE ok" else "BLE off"
    val ssid = KoveState.ssid.value
    val wifi = if (ssid.isNotEmpty() && ssid != "?") "WiFi $ssid" else "WiFi off"
    val aa = when {
        KoveState.androidAuto.value -> "AA ok"
        KoveState.androidAutoStandalone.value -> "AA standalone"
        else -> "AA off"
    }
    KoveLog.add("conn", "estado: $ble · $wifi · $aa")
}