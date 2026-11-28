package es.penlopjo.kovenav.mirror

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MirrorPathGate
import android.os.Build

/**
 * **Las dos puertas del cambio de ruta y la comprobación de campo, solas.** Sale de `MirrorService.kt`
 * por la regla dura 9 de AGENTS.md, y por la norma dura 5: una puerta sin línea no se puede medir en
 * campo. `ACTION_SCREEN_ON` da el espejo, `ACTION_SCREEN_OFF` da el pintado, y la línea de los 12 s
 * escribe qué ruta está viva en palabras que el rider lee en el teléfono.
 *
 * **La regla que se conserva:** el receptor es del servicio. El caso de campo es el teléfono en el
 * bolsillo, donde no hay actividad viva que oiga la pantalla. Los dos broadcast son protegidos, así que
 * API 33 no exige flag de export; el flag se escribe en 33+ para ser explícito.
 */
/** The two doors of the switch: `ACTION_SCREEN_ON` gives the mirror, `ACTION_SCREEN_OFF` gives the
 *  paint. The broadcasts are protected system broadcasts, so API 33 does not demand an export flag;
 *  the flag is written on 33+ to be explicit. The service owns the receiver: the field case is the
 *  phone in the pocket, where no activity is alive to hear the screen. */
internal fun MirrorService.registerScreenReceiver() {
    if (screenReceiver != null) return
    val r = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val on = intent?.action == Intent.ACTION_SCREEN_ON
            KoveState.phoneAwake.value = on
            handler.post {
                if (on) startEspejo() else startPintado()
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
        "el servicio escucha la pantalla del móvil: encendida → espejo (la pantalla del teléfono se " +
            "volca a la TFT, la app no pide teselas), apagada → pintado (la app pinta el frame con " +
            "las teselas en paralelo)",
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
            if (mode == MirrorPathGate.ESPEJO)
                "espejo: display ${encoder?.displayId} · ${encoder?.displayStateLine()} · la pantalla " +
                    "del móvil manda el cuadro · frames=${KoveState.frames.value}"
            else
                "pintado: ${frameSource?.statusLine().orEmpty()} · ${encoder?.glStatus().orEmpty()}",
        )
    }, 12_000L)
}
