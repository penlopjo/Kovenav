package es.penlopjo.kovenav.kove

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import androidx.media.VolumeProviderCompat
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState

/**
 * The ear of the QXS-001 remote.
 *
 * The capture measured on a real unit (`adb shell getevent -l -t /dev/input/event6`,
 * "QXS-001 Keyboard") shows the remote sends **media keys, volume keys and the power key**:
 * `KEY_VOLUMEUP` (▲), `KEY_VOLUMEDOWN` (▼), `KEY_PREVIOUSSONG` (◀), `KEY_NEXTSONG` (▶),
 * `KEY_PLAYPAUSE` (●), and `KEY_POWER` when ◀ or ▶ are held. The rider pressed all 11
 * combos, and the accessibility service logged **nothing**: media, volume and power keys are
 * intercepted by the phone policy before they reach any app window, so `onKeyEvent` never
 * sees them.
 *
 * ## How the phone routes those keys (measured on the bike phone, HyperOS, API 36)
 *
 * `dumpsys media_session` said the truth:
 *
 * - `Media button session is null`, `Last MediaButtonReceiver: com.google.android.youtube`,
 *   while the KoveNav session was the **only** session in the stack, active, playing, with
 *   the media button flags. Android names a session the owner of the media buttons when the
 *   session *becomes* active, so `setActive(true)` on a session that is already active is
 *   ignored by `MediaSessionCompat` and the service never re-registers the owner. The keys
 *   go to the last `MediaButtonReceiver` (YouTube). The fix is to toggle `isActive` off and
 *   on, which is what [claim] does.
 * - `volumeType=LOCAL` means ▲▼ (`KEY_VOLUMEUP` / `KEY_VOLUMEDOWN`) are consumed by the
 *   phone itself and **no app receives them**. With `setPlaybackToRemote` the session becomes
 *   `REMOTE`, and the volume keys are routed to the `VolumeProviderCompat` of the session.
 *   androidx.media 1.7.0 exposes that as [VolumeProviderCompat.onAdjustVolume] (relative
 *   control), which is 1 press = 1 direction, so the ▲▼ stream of the long press arrives as
 *   a stream of directions, which is exactly the fast zoom [RemoteControlManager] wants.
 *
 * The session lives in [QxsMediaBrowserService]: `dumpsys media_session` showed
 * `mediaButtonReceiver=…QxsButtonReceiver` for it, so the background keys reach the manifest
 * receiver, and the presses of a session that owns the buttons come as an `Intent` with a
 * `KeyEvent` in `Intent.EXTRA_KEY_EVENT`.
 *
 * What the rider must know:
 * - `KEY_POWER` cannot be captured by an app, so holding ◀ or ▶ long opens the power menu.
 *   The remote cannot be re-mapped: the USB cable carries no data (the PC enumerated nothing
 *   when it was plugged) and no vendor configuration app is available.
 * - While KoveNav owns the media buttons, a music app does not get them, so the remote
 *   cannot skip tracks. Ownership is refreshed on the [KEEP_MS] beat.
 * - With remote volume, ▲▼ no longer change the phone volume: KoveNav answers them as zoom.
 */
object QxsMediaRemote {

    /** The tag the session is known by, so `dumpsys media_session` can be read by eye. */
    const val SESSION_TAG = "KoveNav-QXS-001"

    /** The beat of the ownership timer. */
    const val KEEP_MS = 5000L

    /** The volume band the provider reports. KoveNav never changes the phone volume, so the
     *  resting value is kept in the middle of the band. */
    const val VOL_MAX = 100
    const val VOL_REST = 50

    private var session: MediaSessionCompat? = null

    /** The main-thread post of the ownership timer, guarded as in [KoveLog]: a JVM unit test
     *  has no main looper. */
    private val handler: Handler? = runCatching { Handler(Looper.getMainLooper()) }.getOrNull()

    /** ▲▼ of the remote, as a relative volume provider. Each press is one direction, so the
     *  auto-repeat stream of a long press becomes a stream of zoom steps. */
    private val volume = object : VolumeProviderCompat(
        VolumeProviderCompat.VOLUME_CONTROL_RELATIVE, VOL_MAX, VOL_REST,
    ) {
        override fun onAdjustVolume(direction: Int) {
            // Measured on the phone with injected keys (24 = ▲, 25 = ▼): each press arrives
            // twice, once with the direction (`1` / `-1`) on the key down and once with `0`
            // on the key release, so `0` must be ignored or every press becomes two zoom
            // steps. The true mute key (164) is not on this unit, and the framework answers
            // it with "Muting remote playback is not supported", so nothing is lost.
            if (direction == RemoteControlManager.DIR_MUTE) return
            val arrow = if (direction == RemoteControlManager.DIR_HIGHER) "▲" else "▼"
            val handled = RemoteControlManager.onVolumeDirection(direction)
            if (!handled) {
                // El anillo y el mapa no atendieron la tecla (menú, preview de AA, bolsillo):
                // la tecla es del rider y el volumen del sistema se mueve con su barra. Banco
                // 2026-12-07: devolver false al framework no bastaba -- «el volumen realmente
                // no sube» --, así que la app mueve el stream de música y pinta su barra.
                val am = appContext?.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
                if (am != null) {
                    val dir = if (direction == RemoteControlManager.DIR_HIGHER) {
                        android.media.AudioManager.ADJUST_RAISE
                    } else {
                        android.media.AudioManager.ADJUST_LOWER
                    }
                    am.adjustStreamVolume(
                        android.media.AudioManager.STREAM_MUSIC, dir,
                        android.media.AudioManager.FLAG_SHOW_UI,
                    )
                    RemoteControlManager.volumeCueAt = System.currentTimeMillis()
                    RemoteControlManager.volumeCueDir = if (direction == RemoteControlManager.DIR_HIGHER) 1 else -1
                }
            }
            syncResting()
            KoveLog.add(
                "mando",
                "proveedor de volumen $arrow dir=$direction " +
                    "capturada=${if (handled) "sí" else "no"}",
            )
        }

        /** Absolute path, not used with relative control: the resting value follows the real
         *  stream so the phone volume bar does not drift (campo 2026-12-07: «baja al momento»
         *  -- el provider devolvía 50 en cada pulsación y la barra saltaba a la mitad). */
        override fun onSetVolumeTo(newVolume: Int) {
            KoveLog.add("mando", "volumen absoluto: $newVolume")
            syncResting()
        }
    }

    /** The beat that re-claims the keys. While the mirror has yielded the buttons to another app
     *  (field decision 3c) this beat must not steal them back, so the whole claim is skipped by
     *  state — not stopped and rearmed — and the silent track is left alone. */
    private val keep = object : Runnable {
        override fun run() {
            if (!MediaClaimState.yielded()) session?.let { claim(it) }
            handler?.postDelayed(this, KEEP_MS)
        }
    }

    private fun playbackOf() =
        PlaybackStateCompat.Builder()
            .setActions(
                PlaybackStateCompat.ACTION_PLAY or
                    PlaybackStateCompat.ACTION_PAUSE or
                    PlaybackStateCompat.ACTION_PLAY_PAUSE,
            )
            .setState(PlaybackStateCompat.STATE_PLAYING, 0L, 1f)
            .build()

    /** A session with no metadata is what the phone ignores as "not really playing": the
     *  HyperOS dump kept KoveNav out of the media button owner while `metadata: null`. */
    private fun metadataOf() =
        MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, SESSION_TAG)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "mando QXS-001")
            .build()

    /** Re-claim the media buttons and the volume keys. The off/on pair is the point: the
     *  service only registers the media button owner when a session *becomes* active, so an
     *  already active session never takes the keys back. */
    private fun claim(s: MediaSessionCompat) {
        s.isActive = false
        s.isActive = true
        runCatching { s.setPlaybackToRemote(volume) }
            .onFailure { e -> KoveLog.add("mando", "remoto de volumen rechazado: ${e.message}") }
        s.setPlaybackState(playbackOf())
        s.setMetadata(metadataOf())
    }

    /**
     * Yield the media buttons to another app — the YIELD action of the claim controller. The
     * session is left paused and inactive and the silent track is stopped, so the system routes
     * the keys to the session that is really playing (field evidence 3c: MIUI keeps the keys on
     * real playback, not on declared state — no real audio plus an inactive session is what moves
     * them). The session is built with the two-argument constructor, so it carries no explicit
     * media button receiver to remove; ownership is what the [claim] `isActive` off/on pair
     * re-takes, exactly as it takes it the first time.
     */
    fun yield(): Boolean {
        val s = session ?: return false
        SilentAudioPlayer.stop()
        runCatching {
            s.setPlaybackState(
                PlaybackStateCompat.Builder()
                    .setActions(
                        PlaybackStateCompat.ACTION_PLAY or
                            PlaybackStateCompat.ACTION_PAUSE or
                            PlaybackStateCompat.ACTION_PLAY_PAUSE,
                    )
                    .setState(PlaybackStateCompat.STATE_PAUSED, 0L, 1f)
                    .build(),
            )
        }
        s.isActive = false
        KoveLog.add(
            "mando",
            "cedo los botones de media a otra app (YIELDED): " +
                "pista silenciosa parada, sesión inactiva y estado en pausa",
        )
        return true
    }

    /** The context of [start], so the relative provider can move the real music stream. */
    @Volatile private var appContext: Context? = null

    /** Reports the provider the real level of the music stream: the band the session claims
     *  must never contradict the volume bar the rider sees. */
    private fun syncResting() {
        val am = appContext?.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return
        val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
        val v = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        volume.setCurrentVolume(if (max > 0) v * VOL_MAX / max else VOL_REST)
    }

    fun start(context: Context) {
        appContext = context
        if (session != null) return
        val s = try {
            MediaSessionCompat(context, SESSION_TAG)
        } catch (e: Exception) {
            KoveLog.add("mando", "no se pudo crear la MediaSessionCompat: ${e.message}")
            return
        }
        s.setCallback(object : MediaSessionCompat.Callback() {
            /** The press of a media key: the intent carries the `KeyEvent`. */
            override fun onMediaButtonEvent(intent: Intent): Boolean {
                val event = try {
                    intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT) as? KeyEvent
                } catch (e: Exception) {
                    null
                }
                if (event == null) return false
                if (MediaClaimState.yielded()) {
                    // Detector del fallo sin necesidad de `dumpsys`: una tecla que llega aquí
                    // estando en YIELDED significa que el yield no saco a KoveNav del ruteo.
                    KoveLog.add(
                        "mando",
                        "tecla en YIELDED: código ${event.keyCode} " +
                            "(${KeyEvent.keyCodeToString(event.keyCode)}) llega a la sesión pese a haber cedido",
                    )
                }
                val handled = RemoteControlManager.onKey(event)
                KoveState.qxsKeys.value =
                    "última tecla ${KeyEvent.keyCodeToString(event.keyCode)} por la sesión de media"
                KoveLog.add(
                    "mando",
                    "sesión: código ${event.keyCode} " +
                        "(${KeyEvent.keyCodeToString(event.keyCode)}) acción=${event.action} " +
                        "capturada=${if (handled) "sí" else "no"}",
                )
                return handled
            }
        })
        s.setFlags(
            MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS,
        )
        session = s
        claim(s)
        // La pista silenciosa hace elegible la sesión ante HyperOS con la pantalla apagada
        // (campo 2026-12-08); el interruptor persistido arranca en ON por defecto.
        if (SilentAudioPrefs.enabled(context)) SilentAudioPlayer.start(context)
        handler?.postDelayed(keep, KEEP_MS)
        KoveLog.add("mando", "sesión de media creada desde el servicio: a la escucha del QXS-001")
    }

    /**
     * Re-claim the media buttons. Called by the [keep] timer, the media poll and the screen-off
     * door. Returns whether there was a session to claim. Re-claiming without real audio is not
     * enough (field lesson 2026-12-08: MIUI keeps the keys on real playback, not on declared
     * state), so the silent track is rearmed here, idempotently, when it is enabled. It never acts
     * while the claim state is YIELDED: the screen-off door already skips via
     * [ScreenOffReclaimRules], and this guard is the backstop for the other callers (field
     * evidence 2026-12-09: six re-claims while another app was really playing).
     */
    fun reclaim(): Boolean {
        if (MediaClaimState.yielded()) {
            // Defense in depth: la puerta de pantalla ya mira ScreenOffReclaimRules, pero
            // reclaim() la llaman también el poll de media y el servicio de accesibilidad.
            // Ninguna debe robar los botones estando en YIELDED (campo 2026-12-09).
            KoveLog.add("mando", "re-claim rechazado (YIELDED, otra app reproduce)")
            return false
        }
        val s = session ?: return false
        claim(s)
        val ctx = appContext
        if (ctx != null && SilentAudioPrefs.enabled(ctx)) SilentAudioPlayer.start(ctx)
        return true
    }

    fun stop() {
        handler?.removeCallbacks(keep)
        SilentAudioPlayer.stop()
        try { session?.release() } catch (_: Exception) {}
        session = null
    }
}
