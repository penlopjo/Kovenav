package es.penlopjo.kovenav

import android.media.projection.MediaProjectionManager
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapBottomBand
import es.penlopjo.kovenav.core.MapTopBand
import es.penlopjo.kovenav.core.MirrorFrame
import es.penlopjo.kovenav.core.MirrorPathGate
import es.penlopjo.kovenav.mirror.MirrorService
import kotlin.math.roundToInt

/**
 * Las puertas del **encaje del espejo** (A36, la lectura del rider del 2026-11-28): el modo de meter la
 * pantalla del teléfono en la TFT y los dos pads de recorte. Salen de `MainActivity.kt` (regla dura 9: la
 * puerta de la TFT es una superficie, y la forma Ajustes se espeja con la misma forma que la carta de ruta).
 *
 * **El camino (pintado / espejo) no es una fila de Ajustes.** El rider entra en cada camino por la puerta que
 * ya tiene: `Conexión con la moto` → `Iniciar mirroring` con la pantalla encendida espeja el teléfono, y el
 * pintado compone su cuadro cuando la pantalla duerne. Dos filas `Pintado` / `Espejo` eran dos selectores de
 * algo que el rider no elige, y el campo lo dijo el 2026-11-28 (`la proyección la hace bien` sin tocarlas),
 * así que se eliminaron. El Flow `KoveState.tftPath` sigue siendo el único, y lo escribe el servicio.
 *
 * **Lo que el campo midió de la mesa** (`tmp/field/2026-11-28-ajustes-camino-tft`): el pad se pedía en mm de la
 * pantalla del teléfono, y la mesa lo pasaba a px con la dpi de la panel (320), así que `23.0 mm` salía como
 * `290 px` cuando lo correcto con la densidad medida del teléfono (`wm density` 450) y la escala de la display
 * (600/1080) son 226 px. Y el slider arrastra flotantes: `23.999998 mm`. Las dos cosas se arreglan aquí: el
 * valor se redondea a décimas, y la línea da los px del teléfono y los px de la display.
 *
 * **La forma Ajustes no se espeja**, así que las claves del prefijo `ajustes/` son de teléfono (norma dura 2,
 * y `tools/ring-keys.ps1` no escanea la forma de menú). doc: `docs/tft-feed.md`, `docs/map-ui.md`.
 */

/** La lectura de las prefs del encaje al arrancar: el rider que eligió `estira` o un pad de 20 mm vuelve a
 *  tenerlo tras el kill del proceso MIUI. El pad se guarda en décimas de mm, y se redondea al leer. */
internal fun MainActivity.loadMirrorFit() {
    KoveState.mirrorMode.value = prefs.getString(MainActivity.KEY_MIRROR_MODE, MirrorFrame.CROP) ?: MirrorFrame.CROP
    KoveState.mirrorPadTopMm.value =
        roundPadMm(prefs.getInt(MainActivity.KEY_MIRROR_PAD_TOP, 0))
    KoveState.mirrorPadBottomMm.value =
        roundPadMm(prefs.getInt(MainActivity.KEY_MIRROR_PAD_BOTTOM, 0))
}

/** El pad guardado en décimas de mm vuelve a un valor limpio: el slider arrastra flotantes, y el campo leyó
 *  `pad de recorte arriba 23.999998 mm` (2026-11-28) y, con la tanda de la tarde, `13.000001 mm` y
 *  `2.0000002 mm`. El redondeado está **en la puerta de escribir**, no sólo en la lectura del arrancar: el Flow
 *  lo consume el productor de textura del espejo en el hilo GL, y un Flow con ruido de flotante entra en la
 *  cuenta de px de la mesa. El pad vive en décimas de mm, y la palabra del rider es un número limpio. */
private fun roundPadMm(tenths: Int): Float = (tenths / 10f).toInt().toFloat()

/** La puerta del modo de encajar (`recorta` / `encaja` / `estira`): la mesa `MirrorFrame` decide la franja, y
 *  la línea dice lo que la franja hace, no el número de la banda. */
internal fun MainActivity.mirrorModeDoor(m: String) {
    KoveState.mirrorMode.value = m
    prefs.edit().putString(MainActivity.KEY_MIRROR_MODE, m).apply()
    KoveLog.add("espejo", "modo de encajar: $m · ${MirrorPathGate.modeLine(m)}")
}

/** La puerta de los dos pads de recorte, en mm de la pantalla del teléfono. El corte es la banda medida **más**
 *  el pad pedido, y la franja se detiene en el suelo de la letra ([MirrorFrame.LETTER_FLOOR_MM]): una franja
 *  cortada por debajo de la carta es una carta que el rider no lee a 60 km/h. El mando no arrastra, así que `●`
 *  es la puerta de un paso ([MirrorFrame.stepUpMm]), y los pads sólo cortan en `recorta`
 *  ([MirrorFrame.padApplies]).
 *
 *  **La línea dice el corte que la mesa saca, no sólo el pad que el rider pidió** (norma dura 5, y la medción
 *  de la tarde del 2026-11-28): con la línea de antes (`pad de recorte abajo 13.000001 mm · 128 px de display`)
 *  el log no decía si la franja se movía, y en el campo hay que poder leer desde la línea que el pad **entra**
 *  en el corte: la banda medida, el pad sumado, y el corte de la display que sale de `MirrorFrame.cropOf`. */
internal fun MainActivity.mirrorPadDoor(top: Boolean, mm: Float) {
    val phoneDpi = resources.displayMetrics.densityDpi
    val v = roundPadMm((mm * 10f).roundToInt()).coerceIn(MirrorFrame.PAD_MIN_MM, MirrorFrame.PAD_MAX_MM)
    val cur = if (top) KoveState.mirrorPadTopMm.value else KoveState.mirrorPadBottomMm.value
    if (v != cur) {
        if (top) KoveState.mirrorPadTopMm.value = v else KoveState.mirrorPadBottomMm.value = v
        prefs.edit()
            .putInt(if (top) MainActivity.KEY_MIRROR_PAD_TOP else MainActivity.KEY_MIRROR_PAD_BOTTOM, (v * 10).toInt())
            .apply()
        val phonePx = MirrorFrame.mmToPhonePx(v, phoneDpi)
        val dm = resources.displayMetrics
        val dh = MirrorFrame.displayOf(dm.widthPixels, dm.heightPixels).second
        val displayPx = MirrorFrame.phonePxToDisplayPx(phonePx, dm.heightPixels, dh)
        val cut = MirrorFrame.cropOf(
            KoveState.mirrorMode.value, dm.widthPixels, dm.heightPixels, phoneDpi, MirrorService.TFT_DPI,
            MapTopBand.bandPx.value, MapBottomBand.topPx.value,
            KoveState.mirrorPadTopMm.value, KoveState.mirrorPadBottomMm.value,
        )
        KoveLog.add(
            "espejo",
            "pad de recorte ${if (top) "arriba" else "abajo"} $v mm · $phonePx px del teléfono · +$displayPx px " +
                "de display · modo ${KoveState.mirrorMode.value} · corte ${cut.topPx}+${cut.bottomPx} px · franja " +
                "${cut.stripH(dh)} px · densidad del teléfono $phoneDpi · suelo de la letra " +
                "${MirrorFrame.stripFloorPx(MirrorService.TFT_DPI)} px de display",
        )
    }
}

/** **La puerta de banco del espejo** (`es.penlopjo.kovenav.DEBUG_TFT_MIRROR`): lanza el diálogo de capturar con
 *  la misma ruta que el dedo del rider (`projectionLauncher` → `KoveRuntime.startMirror` con el resultado).
 *  La puerta del rider (`Iniciar mirroring`) pasa antes por `connectBike`, que pide la red del hotspot de la
 *  moto, y en la mesa de la casa la moto está apagada: `adb` cae a `Ajustes WiFi` del sistema (`com.android
 *  .settings`) y la aceptación nunca llega, así que la display del aspect del teléfono y el encaje no se pueden
 *  medir. Debug (el receiver de banco), con línea propia. */
internal fun MainActivity.benchMirrorDoor() {
    val mgr = getSystemService(MediaProjectionManager::class.java)
    projectionLauncher.launch(mgr.createScreenCaptureIntent())
}
