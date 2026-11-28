package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MirrorFrame
import es.penlopjo.kovenav.core.MirrorPathGate
import es.penlopjo.kovenav.mirror.MirrorService

/**
 * Las puertas del **camino de la TFT** (A36, la petición del rider del 2026-11-28): la fila `Pintado` /
 * `Espejo` de Ajustes, el modo de encajar la pantalla del teléfono en la TFT, y los dos pads de recorte.
 * Salen de `MainActivity.kt` (regla dura 9: la puerta de la TFT es una superficie, y la forma Ajustes se
 * espeja con la misma forma que la carta de ruta).
 *
 * **El camino lo eligió el rider, no la pantalla** (lo que el campo midió el 2026-11-24, `pantalla TFT OFF`
 * y el espejo estirado, `2026-11-24-primera-moto`): la pantalla mandaba el camino, y cada cambio paraba y
 * reconfiguraba el códec, así que el socket de vídeo de la Kove se cerraba y el decoder perdía el stream (la
 * lluvia de parpadeos del bolsillo, `frames=0 bytes=0KB`). La mesa de la regla es `core/MirrorPathGate.kt`,
 * y el Flow `KoveState.tftPath` es el único: el servicio lo lee y cambia el **productor** de la superficie
 * del encoder, nunca el códec.
 *
 * **El anillo se pinta sólo en pintado** (norma dura 2, `MirrorPathGate.ringPainted`): el espejo es la
 * pantalla de otra app (DMD2, OsmAnd, Maps), y esa app es la que gestiona su propio mando, así que la panel
 * pintada no pinta llave sobre la superficie ajena.
 *
 * **La forma Ajustes no se espeja**, así que las claves del prefijo `ajustes/` son de teléfono (norma dura 2, y
 * `tools/ring-keys.ps1` no escanea la forma de menú). doc: `docs/tft-feed.md`, `docs/map-ui.md`.
 */

/** La lectura de las prefs del camino al arrancar: el rider que eligió `Espejo` para ver DMD2 en la Kove
 *  vuelve a tener el mismo camino tras el kill del proceso MIUI. Una clave perdida cae al pintado
 *  ([MirrorPathGate.pathOf]), y el pad se guarda en décimas de mm. */
internal fun MainActivity.loadTftPath() {
    KoveState.tftPath.value = MirrorPathGate.pathOf(prefs.getString(MainActivity.KEY_TFT_PATH, "") ?: "")
    KoveState.mirrorMode.value = prefs.getString(MainActivity.KEY_MIRROR_MODE, MirrorFrame.CROP) ?: MirrorFrame.CROP
    KoveState.mirrorPadTopMm.value =
        (prefs.getInt(MainActivity.KEY_MIRROR_PAD_TOP, 0) / 10f).coerceIn(MirrorFrame.PAD_MIN_MM, MirrorFrame.PAD_MAX_MM)
    KoveState.mirrorPadBottomMm.value =
        (prefs.getInt(MainActivity.KEY_MIRROR_PAD_BOTTOM, 0) / 10f).coerceIn(MirrorFrame.PAD_MIN_MM, MirrorFrame.PAD_MAX_MM)
}

/** La puerta `Pintado` / `Espejo` de Ajustes: escribe el único Flow (`KoveState.tftPath`) y su clave de prefs,
 *  y una línea en las palabras que el rider lee (norma dura 5: una puerta sin línea no se comprueba en el
 *  campo). La misma cadena la pinta la carta. */
internal fun MainActivity.tftPathDoor(p: String) {
    val path = MirrorPathGate.pathOf(p)
    KoveState.tftPath.value = path
    prefs.edit().putString(MainActivity.KEY_TFT_PATH, path).apply()
    KoveLog.add("espejo", "camino de la TFT: $path · ${MirrorPathGate.pathLine(path)}")
}

/** La puerta del modo de encajar (`recorta` / `encaja` / `estira`): la mesa `MirrorFrame` decide la franja, y
 *  la línea dice lo que la franja hace, no el número de la banda. */
internal fun MainActivity.mirrorModeDoor(m: String) {
    KoveState.mirrorMode.value = m
    prefs.edit().putString(MainActivity.KEY_MIRROR_MODE, m).apply()
    KoveLog.add("espejo", "modo de encajar: $m · ${MirrorPathGate.modeLine(m)}")
}

/** La puerta de los dos pads de recorte, en mm de la pantalla del teléfono. El corte es el **max** de la banda
 *  medida y del pad pedido, y la franja se detiene en el suelo de la letra ([MirrorFrame.LETTER_FLOOR_MM]):
 *  una franja cortada por debajo de la carta es una carta que el rider no lee a 60 km/h. El mando no arrastra,
 *  así que `●` es la puerta de un paso ([MirrorFrame.stepUpMm]). */
internal fun MainActivity.mirrorPadDoor(top: Boolean, mm: Float) {
    val v = mm.coerceIn(MirrorFrame.PAD_MIN_MM, MirrorFrame.PAD_MAX_MM)
    val cur = if (top) KoveState.mirrorPadTopMm.value else KoveState.mirrorPadBottomMm.value
    if (v != cur) {
        if (top) KoveState.mirrorPadTopMm.value = v else KoveState.mirrorPadBottomMm.value = v
        prefs.edit()
            .putInt(if (top) MainActivity.KEY_MIRROR_PAD_TOP else MainActivity.KEY_MIRROR_PAD_BOTTOM, (v * 10).toInt())
            .apply()
        KoveLog.add(
            "espejo",
            "pad de recorte ${if (top) "arriba" else "abajo"} $v mm · " +
                "${MirrorFrame.mmToDisplayPx(v, MirrorService.TFT_DPI)} px de display · suelo de la letra " +
                "${MirrorFrame.LETTER_FLOOR_MM} mm",
        )
    }
}
