package es.penlopjo.kovenav.mirror

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.preference.PreferenceManager
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MirrorPathGate
import es.penlopjo.kovenav.kove.MediaClaimState
import es.penlopjo.kovenav.kove.QxsMediaRemote
import es.penlopjo.kovenav.kove.ReclaimOnScreenOffPrefs
import es.penlopjo.kovenav.kove.ScreenOffReclaimRules
import es.penlopjo.kovenav.kove.BleAutoConnect
import es.penlopjo.kovenav.wifi.WifiProbe
import android.os.Build
import android.os.SystemClock

/**
 * **Las dos puertas del cambio de ruta y la comprobación de campo, solas.** Sale de `MirrorService.kt`
 * por la regla dura 9 de AGENTS.md, y por la norma dura 5: una puerta sin línea no se puede medir en
 * campo.
 *
 * El panel propio espeja la pantalla del teléfono con el móvil encendido (opción A del rider,
 * 2026-12-10) y pinta su cuadro GL al dormir; el espejo explícito conserva su camino. La puerta
 * escribe el estado medido de la display y los contadores.
 *
 * **La regla que se conserva:** el receptor es del servicio. El caso de campo es el teléfono en el bolsillo,
 * donde no hay actividad viva que oiga la pantalla. Los dos broadcast son protegidos, así que API 33 no exige
 * flag de export; el flag se escribe en 33+ para ser explícito.
 */
internal fun MirrorService.registerScreenReceiver() {
    if (screenReceiver != null) return
    val r = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val on = intent?.action == Intent.ACTION_SCREEN_ON
            KoveState.phoneAwake.value = on
            handler.post {
                val before = mode
                val started = SystemClock.elapsedRealtime()
                KoveLog.add("TFT", "pantalla del móvil ${if (on) "ENCENDIDA" else "APAGADA"} · inicio transición desde $before · vídeo=${KoveState.videoConnected.value}")
                if (appPanelSelected && !benchPaint) {
                    // Con la opcion Android Auto on el camino es pintado en los dos estados de la
                    // pantalla (MirrorPathGate.panelPathForScreen): el frame de Android Auto lo pinta
                    // el escritor GL igual con el móvil en la mano que en el bolsillo.
                    when (MirrorPathGate.screenTarget(appPanelSelected, mode, on, KoveState.androidAuto.value)) {
                        MirrorPathGate.VENTANA -> startAppWindow()
                        MirrorPathGate.ESPEJO -> startMirrorScreenDoor()
                        MirrorPathGate.PINTADO -> startPintado()
                    }
                }
                screenDoor(on)
                // Re-claim de los botones multimedia al apagarse la pantalla: MIUI puede soltar
                // la propiedad mientras el teléfono duerme (campo 2026-12-08). El interruptor
                // persistido arranca en ON. Se respeta el estado YIELDED (ScreenOffReclaimRules):
                // con otra app reproduciendo la puerta omite el re-claim en vez de robarle los
                // botones -- demostrado en banco 2026-12-09, seis re-claims en YIELDED. El estado
                // se lee AQUÍ, en el momento de decidir (dentro del handler.post), no al registrar
                // el receiver: el yield puede haber cambiado entre medias.
                if (!on) {
                    val flag = ReclaimOnScreenOffPrefs.enabled(this@registerScreenReceiver)
                    val yielded = MediaClaimState.yielded()
                    when (ScreenOffReclaimRules.decide(flag, yielded)) {
                        ScreenOffReclaimRules.Outcome.RECLAIM -> {
                            val claimed = QxsMediaRemote.reclaim()
                            KoveLog.add(
                                "mando",
                                if (claimed) "pantalla apagada: sesión re-clamada (flag ON, había sesión)"
                                else "pantalla apagada: nada que re-clamar (flag ON, no había sesión)",
                            )
                        }
                        ScreenOffReclaimRules.Outcome.SKIP_FLAG_OFF ->
                            KoveLog.add("mando", "pantalla apagada: re-claim omitido (flag OFF)")
                        ScreenOffReclaimRules.Outcome.SKIP_YIELDED ->
                            KoveLog.add(
                                "mando",
                                "pantalla apagada: re-claim omitido (YIELDED, otra app reproduce)",
                            )
                    }
                }
                KoveLog.add(
                    "TFT",
                    "transición $before → $mode · ${SystemClock.elapsedRealtime() - started} ms · " +
                        "vídeo=${KoveState.videoConnected.value} · códec=${encoder?.isRunning()} · " +
                        "bits=${encoder?.currentBitFactor} · clave=${encoder?.currentKeyframes} s · ${encoder?.glStatus()}",
                )
            }
        }
    }
    val filter = IntentFilter().apply {
        addAction(Intent.ACTION_SCREEN_ON)
        addAction(Intent.ACTION_SCREEN_OFF)
    }
    if (Build.VERSION.SDK_INT >= 33) {
        registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED)
    } else {
        registerReceiver(r, filter)
    }
    screenReceiver = r
    KoveLog.add(
        "espejo",
        "el servicio escucha la pantalla: el panel propio cambia entre ventana y pintado; " +
            "el espejo explícito conserva su camino",
    )
}

internal fun MirrorService.unregisterScreenReceiver() {
    screenReceiver?.let { runCatching { unregisterReceiver(it) } }
    screenReceiver = null
}

/**
 * Field diagnosis without a PC: what has to happen for the TFT to show the map.
 * The TFT opens the control port (17818), the phone sends the mirroring flags,
 * and the TFT then opens the video port (15456). If a step is missing, the log
 * says which one, in words the rider can read on the phone.
 */
internal fun MirrorService.scheduleFieldCheck() {
    handler.postDelayed({
        KoveLog.add(
            "svc",
            "estado:${KoveState.tftWindow.value} display=${KoveState.tftDisplayId.value} " +
                "control=${KoveState.controlConnected.value} " +
                "vídeo=${KoveState.videoConnected.value} frames=${KoveState.frames.value}",
        )
        if (!KoveState.controlConnected.value) {
            KoveLog.add(
                "svc",
                "la TFT no abrió el puerto de control (17818): el teléfono debe estar " +
                    "conectado al hotspot CQKY_… con la moto encendida",
            )
        } else if (!KoveState.videoConnected.value) {
            KoveLog.add(
                "svc",
                "la TFT abrió control pero no el puerto de vídeo (15456): la pantalla " +
                    "de la moto quedará negra",
            )
        }
        // In the paint mode there is no window and no display by design; in the mirror mode the
        // picture is the window on the display, so the line the rider reads is the path the encoder
        // is being fed by right now.
        KoveLog.add(
            "svc",
            when (mode) {
                MirrorPathGate.ESPEJO ->
                    "espejo: display ${encoder?.displayId} · ${encoder?.displayStateLine()} · " +
                        "la pantalla del móvil manda el cuadro · frames=${KoveState.frames.value}"
                MirrorPathGate.VENTANA ->
                    "ventana propia: ${encoder?.displayStateLine()} · frames=${KoveState.frames.value}"
                else -> "pintado: ${frameSource?.statusLine().orEmpty()} · ${encoder?.glStatus().orEmpty()}"
            },
        )
    }, 12_000L)
}

/** **La opción A del rider (2026-12-10): pantalla encendida, la TFT espeja la pantalla del
 *  teléfono.** La puerta es la del espejo de siempre: con consentimiento, el productor del códec
 *  pasa a ser la textura de la captura; sin consentimiento la puerta queda cerrada y el pintado
 *  toma el encoder ([MirrorPathGate.mirrorStartAllowed]), así que la TFT nunca se queda sin cuadro.
 *  Una línea por puerta (norma dura 5): el rider puede medir en campo qué camino abrió. */
internal fun MirrorService.startMirrorScreenDoor() {
    val prefs = PreferenceManager.getDefaultSharedPreferences(this)
    val mac = BleAutoConnect.resolveBikeMac(this, prefs)
    val ssid = prefs.getString(WifiProbe.KEY_SSID, "").orEmpty()
    KoveLog.add(
        "TFT",
        "pantalla del móvil encendida: el camino pide el espejo · mac $mac · ssid $ssid · " +
            "sin consentimiento de captura la puerta cede al pintado",
    )
    stopAppWindow()
    if (encoder != null) {
        // Sesión viva: el códec y el socket ya existen y `startMirror` saldría en silencio por
        // `tcp != null` (medido en campo 21:40:37: la puerta pidió el espejo y el pintado siguió
        // alimentando el códec). El relevo de productor es `startEspejo`, que guarda consentimiento
        // y token por su cuenta y escribe su propia línea de puerta.
        startEspejo()
        return
    }
    startMirror(mac, ssid)
}
