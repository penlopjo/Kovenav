package es.penlopjo.kovenav.kove

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.KeyEvent
import es.penlopjo.kovenav.core.KoveLog

/**
 * The manifest receiver of the media buttons. When KoveNav is not in the foreground, the
 * system delivers the press as a `MEDIA_BUTTON` broadcast, and this receiver is the async
 * answer of [QxsMediaBrowserService]: the key goes to [RemoteControlManager].
 *
 * `android:isAsync="true"` in the manifest is what lets the keys reach a background app
 * without waking the UI (API 29+, and the app targets 31+).
 */
class QxsButtonReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val event = try {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT) as? KeyEvent
        } catch (e: Exception) {
            null
        }
        if (event == null) return
        val handled = RemoteControlManager.onKey(event)
        KoveLog.add(
            "mando",
            "broadcast: código ${event.keyCode} " +
                "(${KeyEvent.keyCodeToString(event.keyCode)}) capturada=${if (handled) "sí" else "no"}",
        )
    }

    companion object {
        /** The intent filter the manifest declares, kept here for the docs. */
        fun filter(): IntentFilter = IntentFilter(Intent.ACTION_MEDIA_BUTTON)
    }
}
