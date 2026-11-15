package es.penlopjo.kovenav.kove

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.os.Build
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.kove.KoveProtocol
import android.os.Handler
import android.os.Looper

/**
 * Reads the music the rider is playing and pushes it to the Kove dash music player.
 * Android only lets an accessibility service list the active media sessions, so this
 * service is the media reader: it polls the active session every 2 s while mirroring
 * is on, and sends `{"msg_id":27,"func":"MUSIC","act":"ret_msg",…}` over BLE.
 *
 * It is also the **ear of the QXS-001 remote**: the remote pairs as a Bluetooth HID
 * keyboard, so its presses arrive as key events, and `onKeyEvent` is the only place
 * that sees them with any app in front (see [RemoteControlManager]).
 *
 * The rider enables it once in the system Accessibility page (the app has a button
 * that opens that page). Without the permission, KoveNav keeps mirroring and
 * navigation, only the music title and the remote buttons are missing.
 */
class KoveAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var lastTitle = ""

    private val poll = object : Runnable {
        override fun run() {
            if (KoveState.mirroring.value) readMedia()
            handler.postDelayed(this, 2000L)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Nothing to observe: metadata is polled, media sessions do not emit events.
    }

    override fun onInterrupt() = Unit

    override fun onServiceConnected() {
        super.onServiceConnected()
        KoveState.accessibilityGranted.value = true
        RemoteControlManager.init(applicationContext)
        // Android 14 only hands key events to services that ask for them; without this
        // flag the QXS-001 presses never reach onKeyEvent on a modern phone.
        serviceInfo?.let { info ->
            // Android 14 (API 34) made the key-event filter opt-in: without this flag the
            // service sees the presses but cannot consume them, so a direction key of the
            // remote also scrolls whatever app is in front.
            if (Build.VERSION.SDK_INT >= 34) {
                info.flags = info.flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            }
            serviceInfo = info
        }
        KoveLog.add("media", "servicio de accesibilidad conectado (música + mando QXS-001)")
        handler.postDelayed(poll, 2000L)
    }

    /**
     * One press of the QXS-001 remote. Returning true consumes it, so the direction keys
     * do not scroll the UI of the app the rider has in front (music, the dialer).
     */
    override fun onKeyEvent(event: KeyEvent): Boolean = RemoteControlManager.onKey(event)

    override fun onDestroy() {
        handler.removeCallbacks(poll)
        KoveState.accessibilityGranted.value = false
        KoveLog.add("media", "servicio de accesibilidad destruido")
        super.onDestroy()
    }

    private fun readMedia() {
        val mgr = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        val me = ComponentName(applicationContext, KoveAccessibilityService::class.java)
        val controllers = try {
            mgr.getActiveSessions(me)
        } catch (e: Exception) {
            KoveLog.add("media", "getActiveSessions denegado: ${e.message}")
            return
        }
        val best = controllers.firstOrNull { c ->
            c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) != null
        } ?: return
        val m = best.metadata ?: return
        val title = m.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        if (title.isEmpty() || title == lastTitle) return
        lastTitle = title
        val artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        val album = m.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
        KoveState.mediaTitle.value = "$title · $artist"
        KoveLog.add("media", "$title · $artist → TFT")
        KoveRuntime.ble?.sendJson(KoveProtocol.musicJson(title, artist, album))
    }
}
