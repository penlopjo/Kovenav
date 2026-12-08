package es.penlopjo.kovenav.kove

import android.os.Bundle
import android.support.v4.media.MediaBrowserCompat
import androidx.media.MediaBrowserServiceCompat
import es.penlopjo.kovenav.core.KoveLog

/**
 * The service that owns the media session, which is what makes the media keys of the QXS-001
 * reach KoveNav.
 *
 * `dumpsys media_session` on the phone said the truth: the KoveNav session was active,
 * playing, with the media button flags, and the system still reported **`Media button session
 * is null`**, sending the keys to the last `MediaButtonReceiver` (YouTube). Android names a
 * session the owner of the media buttons only when it comes from a `MediaBrowserService`, so
 * the session is built in this service.
 *
 * Standard boilerplate: the session is created in [onCreate] through [QxsMediaRemote], no
 * media library is exposed to other apps (the root is a placeholder with no children), and
 * [QxsButtonReceiver] in the manifest answers the keys when KoveNav is in background.
 */
class QxsMediaBrowserService : MediaBrowserServiceCompat() {

    override fun onCreate() {
        super.onCreate()
        QxsMediaRemote.start(applicationContext)
        KoveLog.add("mando", "servicio de sesión de media vivo: KoveNav reclama los botones")
    }

    /** Al morir el servicio se suelta la sesión y la pista silenciosa, para no dejar nada colgado. */
    override fun onDestroy() {
        QxsMediaRemote.stop()
        super.onDestroy()
    }

    override fun onGetRoot(
        clientPackageName: String,
        clientUid: Int,
        rootHints: Bundle?,
    ): MediaBrowserServiceCompat.BrowserRoot = MediaBrowserServiceCompat.BrowserRoot(ROOT_ID, null)

    override fun onLoadChildren(
        parentId: String,
        result: Result<List<MediaBrowserCompat.MediaItem>>,
    ) {
        result.sendResult(mutableListOf())
    }

    private companion object {
        /** The placeholder root: KoveNav exposes no media library, only the keys. */
        const val ROOT_ID = "kovenav"
    }
}
