package es.penlopjo.kovenav.mirror

import android.content.Context
import android.os.SystemClock
import android.security.KeyChain
import es.penlopjo.kovenav.AUTO_IDENTITY_ALIAS
import es.penlopjo.kovenav.AUTO_IDENTITY_PREFS
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MirrorPathGate
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * **La puerta de Android Auto, sola.** Sale de `MirrorPaintLoop.kt` por la regla dura 9 de AGENTS.md:
 * el dial, el cooldown y la caida son de la opcion, no del latido del pintado.
 *
 * **La regla que trajo la tanda del 2026-12-05** (`tmp/device/2026-12-05-auto-toggle/kk3.log`): la puerta
 * vivia solo dentro de `paintTick()`, y `startAppWindow` cierra el bucle de pintura (`stopPintadoPath` →
 * `removeCallbacks(paintLoop)`). Cuando la TFT volvio al camino ventana (15:45:18, `TCP: all servers
 * closed`), el cooldown de 30 s expiro pero **nadie volvio a dialar**: 1 `dialled` en 7459 lineas de log,
 * y la linea «el camino es ventana» escrita 0 veces — la puerta no se evaluaba nunca. La puerta ahora
 * late sola cada 5 s desde el ticker del servicio, **independiente del camino**, y el latido del pintado
 * solo consume el frame decodificado.
 *
 * El enlace ([AndroidAutoLink]) escribe sus propias caidas (servidor ausente, servidor mudo, sesion
 * cerrada); la puerta solo observa el estado terminal, deja el cooldown y vuelve a dialar cuando el
 * camino pintado este vivo.
 *
 * **Con la opcion on, Android Auto pinta con el móvil encendido y dormido** (la lectura del rider del
 * 2026-12-05): el frame es un bitmap que el escritor GL pinta en los dos estados, y el enrutado lo fija
 * `MirrorPathGate.panelPathForScreen` (pintado siempre). La puerta cambia ventana → pintado si el rider
 * enciende la opcion con el servicio vivo; en espejo (la pantalla de otra app) no diala: ahi no hay
 * escritor GL y el dial seria un socket desperdiciado.
 */
private var lastAutoPathWarn = 0L

/** Lo que la puerta hace cada 5 s: dialar, ver la caida, dejar el cooldown y nombrar el camino que falta. */
internal fun MirrorService.androidAutoGate() {
    val auto = androidAutoLink
    val standalone = KoveState.androidAutoStandalone.value
    if (!KoveState.androidAuto.value && !standalone) {
        // Las dos opciones se apagaron (Ajustes): el enlace se suelta y el paint loop consume la carta otra vez.
        if (auto != null) {
            auto.stop()
            androidAutoLink = null
            androidAutoFramesSeen = 0L
        }
        lastAutoOption = null
        return
    }
    // **El rider cambió de origen**: el cooldown de la opción anterior no bloquea el dial de la
    // nueva. Campo 2026-12-06: la falla de Open Headunit (17:05:34) dejó 30 s de cooldown; la opción
    // autónoma encendida a las 17:05:37 no dialó y la puerta calló -- el rider vio la carta, probó
    // el otro interruptor y el ciclo se repitió. Ahora el cambio de opción limpia el cooldown y
    // escribe la línea (norma dura 5).
    val option = if (standalone) "autónoma" else "Open Headunit"
    if (option != lastAutoOption) {
        lastAutoOption = option
        if (androidAutoCooldownUntil != 0L) {
            KoveLog.add("android-auto", "el rider eligió la opción $option: el cooldown se limpia y el dial entra ya")
            androidAutoCooldownUntil = 0L
        }
    }
    // **Una opción encendida a la vez**: las dos pintan la misma TFT, así que un enlace del
    // origen equivocado se suelta aquí y el dial del origen elegido entra en el latido siguiente.
    if (standalone != (auto is AndroidAutoStandaloneLink) && auto != null) {
        KoveLog.add(
            "android-auto",
            if (standalone) "la opción autónoma toma el pintado: se suelta la segunda pantalla de Open Headunit"
            else "la opción de Open Headunit toma el pintado: se suelta la sesión autónoma",
        )
        auto.stop()
        androidAutoLink = null
        androidAutoFramesSeen = 0L
        androidAutoDisplayed = false
    }
    // **Con la opcion on el camino del panel es pintado en los dos estados de la pantalla**
    // (`MirrorPathGate.panelPathForScreen`). Si el rider enciende la opcion con el servicio vivo y el
    // móvil despierto, el camino puede quedar en ventana: aqui se cambia a pintado (la puerta escribe
    // la linea, norma dura 5) y el dial entra en el latido siguiente.
    if (mode == MirrorPathGate.VENTANA && encoder != null) {
        KoveLog.add(
            "android-auto",
            "la opcion on fija el camino pintado (movil encendido o dormido): se cambia de ventana a " +
                "pintado para que el escritor GL reciba el frame de Android Auto",
        )
        startPintado()
        return
    }
    // **El camino pintado es el unico con escritor GL**: en espejo (la pantalla de otra app) no hay
    // nada que pintar. La linea nombra el camino medido (norma dura 5) y se throttlea.
    if (encoder == null || frameSource == null) {
        if (auto != null) {
            auto.stop()
            androidAutoLink = null
            androidAutoFramesSeen = 0L
        }
        if (SystemClock.elapsedRealtime() - lastAutoPathWarn > 30_000L) {
            lastAutoPathWarn = SystemClock.elapsedRealtime()
            KoveLog.add(
                "android-auto",
                "el camino es $mode (sin escritor GL): Android Auto no puede pintar; el dial espera al " +
                    "camino pintado (movil dormido / bolsillo) -- la carta sigue (mapa)",
            )
        }
        return
    }
    if (auto != null && (auto.state == "failed" || auto.state == "lost")) {
        val riderExit = auto.lastError.startsWith(AUTO_RIDER_EXIT)
        KoveLog.add(
            "android-auto",
            if (riderExit) {
                "Android Auto cerrado desde su lanzador (Salir) -- vuelve el mapa · no se reabre en 10 min"
            } else {
                "Android Auto se cayo (${auto.lastError.ifEmpty { "sin detalle" }}) -- la carta sigue (mapa) · " +
                    "reintento en 30 s"
            },
        )
        auto.stop()
        androidAutoLink = null
        androidAutoFramesSeen = 0L
        androidAutoCooldownUntil = SystemClock.elapsedRealtime() + if (riderExit) 600_000L else 30_000L
        return
    }
    if (auto != null) return // vivo: el latido del pintado consume sus frames
    if (SystemClock.elapsedRealtime() < androidAutoCooldownUntil) return
    if (standalone) {
        // **KeyChain se niega al hilo principal** (campo 2026-12-06: `calling this from your
        // main thread can lead to deadlock`; el ticker late desde el handler del servicio). La
        // puerta solo comprueba el alias seleccionado (prefs, seguro en el hilo principal); la
        // clave y la cadena las lee el hilo del enlace. Sin alias, la puerta lo nombra y deja
        // el cooldown (norma dura 5).
        val alias = getSharedPreferences(AUTO_IDENTITY_PREFS, Context.MODE_PRIVATE)
            .getString(AUTO_IDENTITY_ALIAS, null)
        if (alias == null) {
            KoveLog.add(
                "android-auto",
                "la opción autónoma falta de credencial: instala una y selecciónala en Ajustes → " +
                    "Android Auto; el dial espera -- la carta sigue (mapa) · reintento en 30 s",
            )
            androidAutoCooldownUntil = SystemClock.elapsedRealtime() + 30_000L
            return
        }
        androidAutoLink = AndroidAutoStandaloneLink { standaloneAutoSslContext() }.also { it.start() }
        return
    }
    // Open Headunit owns the Android Auto session; only its secondary video is read here.
    androidAutoLink = AndroidAutoLink().also { it.start() }
}

/**
 * El contexto TLS de la sesión autónoma: la clave de cliente instalada en KeyChain con una
 * confianza **total** en el servidor, la posición experimental del banco (docs/android-auto.md):
 * sin una fuente independiente que autentique el certificado, otra aplicación local podría
 * suplantar el servidor y recibir datos de la sesión.
 *
 * **Se llama desde el hilo del enlace, nunca desde el de la puerta**: KeyChain se niega al hilo
 * principal (`calling this from your main thread can lead to deadlock`, campo 2026-12-06) y la
 * puerta late desde el handler del servicio. Devuelve null si el acceso fue revocado o la clave
 * ya no está: el enlace lo nombra en su log y cae a `failed`.
 */
internal fun MirrorService.standaloneAutoSslContext(): SSLContext? {
    val prefs = getSharedPreferences(AUTO_IDENTITY_PREFS, Context.MODE_PRIVATE)
    val alias = prefs.getString(AUTO_IDENTITY_ALIAS, null) ?: return null
    val key = try {
        KeyChain.getPrivateKey(this, alias)
    } catch (e: Exception) {
        KoveLog.add("android-auto", "la credencial de KeyChain no está disponible: ${e.message}")
        return null
    } ?: return null
    val chain = try {
        KeyChain.getCertificateChain(this, alias)
    } catch (e: Exception) {
        KoveLog.add("android-auto", "la cadena de KeyChain no está disponible: ${e.message}")
        return null
    } ?: return null
    val trustAll = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
    return try {
        SSLContext.getInstance("TLS").apply {
            init(arrayOf(AutoClientKeyManager(key, chain)), arrayOf(trustAll), null)
        }
    } catch (e: Exception) {
        KoveLog.add("android-auto", "no se pudo construir el contexto TLS de la sesión autónoma: ${e.message}")
        null
    }
}