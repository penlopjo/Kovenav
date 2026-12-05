package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState

/** **Android Auto**: off por defecto, persistente en prefs (como el resto de reglas del espejo). */
const val ANDROID_AUTO_KEY = "android_auto"

/**
 * **El interruptor de Android Auto** (Ajustes): el pintado de Android Auto en la TFT. El enlace
 * (dial 5277 → decodificar h264 → pintar en el pipeline propio) esta implementado, pero **SIN prueba
 * fisica en moto**: la moto no esta conectada, asi que la linea dice eso y no afirma nada de la TFT.
 * El pintado lo cede el latido del pintado ([mirror/MirrorPaintLoop.kt]).
 */

/** La puerta del interruptor: escribe el log honesto con lo que se hace o no se ha probado. */
internal fun MainActivity.androidAutoDoor(on: Boolean) {
    KoveState.androidAuto.value = on
    prefs.edit().putBoolean(ANDROID_AUTO_KEY, on).apply()
    KoveLog.add(
        "android-auto",
        if (on) "opcion on: el enlace (dial 5277 → decode h264 → pintar) esta implementado pero SIN prueba fisica en moto (falta la TFT)"
        else "opcion off",
    )
}
