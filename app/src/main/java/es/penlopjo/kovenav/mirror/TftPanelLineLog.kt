package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RouteLine

/**
 * **La puerta de log de la línea pintada** (A32, norma dura 5: una puerta sin log no se puede
 * comprobar en el campo).
 *
 * El raíl de la Kove escribe la **misma medida** que el raíl del teléfono: la cota de lo que se ve
 * desde el manillar (`RouteLine.cutWords`, con la más lejos que entra y la más cerca que se queda
 * fuera), las filas que caben en el raíl medido y las caídas de `RouteLine.lay`. La línea sale solo
 * cuando cambia algo que el campo lee, porque el pintado paga el frame a 30 fps.
 *
 * La otra mitad de la puerta es la **carta cerrada**. Medido en el banco del 2026-11-28
 * (`tools/tft-bank.ps1`, teléfono Xiaomi, sin moto): la sesión entera no escribió ni una línea
 * `línea TFT`, y la única pista era `espejo de UI apagado` — la carta estaba cerrada por `UI en TFT`,
 * y el log no decía la razón. Una carta que se cierra en silencio es la puerta que no se puede
 * comprobar en la carretera, así que la razón se escribe **una vez**, con las palabras que el campo
 * lee, y se guarda la última razón escrita para no repetir a 30 fps.
 */

// El dedup de las dos líneas (el pintado corre a 30 fps y la línea se escribe solo cuando cambia
// algo que el campo lee): las filas, las caídas de `lay`, y el tamaño del corredor — una re-busca
// que no mueve filas ni caídas sí mueve la **medida de la cota**, y esa medida entra en el sig.
internal var lastLineRows = -1
internal var lastLineFallen = -1
internal var lastLineCorridor = -1
internal var lastLineGate = ""

/** La línea del raíl pintado, o `null` cuando nada que el campo lee cambió. */
internal fun linePaintLog(
    railHpx: Int,
    rows: Int,
    fallen: Int,
    corridor: Int,
    pois: List<RoadPoi>,
    road: List<Pair<Double, Double>>,
    kinds: Set<String>,
): String? {
    if (rows == lastLineRows && fallen == lastLineFallen && corridor == lastLineCorridor) return null
    lastLineRows = rows
    lastLineFallen = fallen
    lastLineCorridor = corridor
    return "línea TFT: $rows fila(s) en ${railHpx}px de rail · $fallen caída(s) · " +
        "${RouteLine.kindsLabel(kinds)} · ${RouteLine.cutWords(pois, road, kinds)}"
}

/** La razón de la carta cerrada, o `null` cuando la razón no cambió. Abierta, la línea la escribe
 *  el raíl, así que la razón de la carta abierta no se registra. */
internal fun lineGateLog(uiMirrored: Boolean, roadSize: Int, rows: Int): String? {
    val words = when {
        !uiMirrored -> "carta cerrada: UI en TFT apagado"
        roadSize < 2 -> "carta cerrada: sin carretera medida ($roadSize punto(s))"
        rows == 0 -> "carta cerrada: el raíl no tiene filas (el corredor no dejó marcas)"
        else -> "carta abierta"
    }
    if (words == lastLineGate) return null
    lastLineGate = words
    if (words == "carta abierta") return null
    return words
}
