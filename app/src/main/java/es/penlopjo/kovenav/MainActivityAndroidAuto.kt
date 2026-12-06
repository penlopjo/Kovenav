package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState

/** **Android Auto**: off por defecto, persistente en prefs (como el resto de reglas del espejo). */
const val ANDROID_AUTO_KEY = "android_auto"

/** **La opción autónoma**: off por defecto, persistente en prefs. Diala al servidor de unidad
 *  principal (5277) con la sesión propia de KoveNav, en vez de leer la segunda pantalla de
 *  Open Headunit. Experimental y sin prueba física en moto. */
const val ANDROID_AUTO_STANDALONE_KEY = "android_auto_standalone"

/**
 * **El interruptor de Android Auto** (Ajustes): el pintado de Android Auto en la TFT. El enlace
 * (Open Headunit en 5000 → decodificar h264 → pintar) esta implementado, pero **SIN prueba
 * fisica en moto**: la moto no esta conectada, asi que la linea dice eso y no afirma nada de la TFT.
 * El pintado lo cede el latido del pintado ([mirror/MirrorPaintLoop.kt]).
 */

/** La puerta del interruptor: escribe el log honesto con lo que se hace o no se ha probado. */
internal fun MainActivity.androidAutoDoor(on: Boolean) {
    KoveState.androidAuto.value = on
    prefs.edit().putBoolean(ANDROID_AUTO_KEY, on).apply()
    if (on && KoveState.androidAutoStandalone.value) {
        // Las dos opciones pintan la misma TFT: una encendida a la vez (ver androidAutoStandaloneDoor).
        KoveState.androidAutoStandalone.value = false
        prefs.edit().putBoolean(ANDROID_AUTO_STANDALONE_KEY, false).apply()
    }
    KoveLog.add(
        "android-auto",
        if (on) "opcion on: segunda pantalla de Open Headunit por 127.0.0.1:5000; sin prueba fisica en moto"
        else "opcion off",
    )
}

/** La puerta de la opción autónoma: la sesión propia de KoveNav al servidor de unidad principal.
 *  El log dice lo que es y lo que no se ha probado; no afirma imagen, mando ni audio. */
internal fun MainActivity.androidAutoStandaloneDoor(on: Boolean) {
    KoveState.androidAutoStandalone.value = on
    prefs.edit().putBoolean(ANDROID_AUTO_STANDALONE_KEY, on).apply()
    if (on && KoveState.androidAuto.value) {
        KoveState.androidAuto.value = false
        prefs.edit().putBoolean(ANDROID_AUTO_KEY, false).apply()
    }
    KoveLog.add(
        "android-auto",
        if (on) "opcion autonoma on: sesion propia al servidor de unidad principal (5277); " +
            "experimental, sin autenticar el servidor, sin prueba fisica en moto"
        else "opcion autonoma off",
    )
}
