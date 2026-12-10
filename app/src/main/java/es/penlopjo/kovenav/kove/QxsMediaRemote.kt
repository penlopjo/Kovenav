package es.penlopjo.kovenav.kove

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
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

    /** Debug switch (field 2026-12-08, bench matrix): a silent [AudioTrack] turns this session into
     *  a real player for MIUI's key routing -- a session that declares `PLAYING` without emitting
     *  audio is easy to discard, and the field log showed MIUI keeping the keys with YouTube's
     *  "last known PendingIntent" even while this session was `active=true`. `USAGE_MEDIA`, real
     *  zero volume, stream mode with a small buffer. Off by default. */
    internal var silentAudio = false

    /** Debug switch: re-claim the session on `ACTION_SCREEN_OFF` (the door in
     *  [es.penlopjo.kovenav.mirror.registerScreenReceiver]), so the ownership MIUI may have dropped
     *  while the screen sleeps is taken back before the rider presses a key. Off by default. */
    internal var reclaimOnScreenOff = false

    private var silentTrack: AudioTrack? = null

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
                // La sincronización del nivel del provider va SOLO cuando la app ha movido el
                // stream: setCurrentVolume hacía que MIUI pintara su barra de volumen en cada
                // pulsación (stream 148), y dentro del modo cursor eso era «sube el volumen»
                // cuando el nivel medido no cambiaba (5 -> 5 en dumpsys audio).
                syncResting()
            }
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

    /** The beat that re-claims the keys. */
    private val keep = object : Runnable {
        override fun run() {
            session?.let { claim(it) }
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
            // Receiver explícito de los botones multimedia (campo 2026-12-08): la sesión se
            // creaba sin él y MIUI nunca la registró como «last known PendingIntent» -- con la
            // pantalla apagada las teclas caían en YouTube (dumpsys: «Media button session is
            // null»). Con ComponentName + PendingIntent el enlace de botones apunta a
            // QxsButtonReceiver, que ya las lleva a RemoteControlManager.onKey. MUTABLE: el
            // sistema rellena el KeyEvent al lanzarla (IMMUTABLE impediría ese relleno).
            val buttonPi = PendingIntent.getBroadcast(
                context, 0,
                Intent(context, QxsButtonReceiver::class.java)
                    .setAction(Intent.ACTION_MEDIA_BUTTON),
                PendingIntent.FLAG_MUTABLE,
            )
            MediaSessionCompat(
                context, SESSION_TAG,
                ComponentName(context, QxsButtonReceiver::class.java), buttonPi,
            )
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
        handler?.postDelayed(keep, KEEP_MS)
        KoveLog.add("mando", "sesión de media creada desde el servicio: a la escucha del QXS-001")
        registerButtonReceiver(context)
        if (silentAudio) startSilentAudio()
    }

    /**
     * Registers [QxsButtonReceiver] with AudioManager as the media-button receiver
     * (field 2026-12-08): MIUI/HyperOS sends the remote's keys with the screen off to the
     * "last known PendingIntent" (`PendingIntentHolder: Sending KeyEvent ... to the last
     * known PendingIntent`) and that slot belonged to YouTube -- the keys vanished. The
     * session alone does not take the slot; this deprecated API is still present in API 36
     * and it is the only door an app has to claim it.
     */
    @Suppress("DEPRECATION")
    private fun registerButtonReceiver(context: Context) {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            am.registerMediaButtonEventReceiver(ComponentName(context, QxsButtonReceiver::class.java))
            KoveLog.add("mando", "receiver de botones registrado en AudioManager (slot de MIUI)")
        }.onFailure { e ->
            KoveLog.add("mando", "AudioManager rechazó el receiver: ${e.message}")
        }
    }

    /** Toggles the silent-audio switch from the debug bench (`am broadcast … DEBUG_REMOTE`):
     *  starting it while the session lives starts the track at once; stopping it releases it. */
    fun setSilentAudio(on: Boolean) {
        silentAudio = on
        KoveLog.add("mando", "interruptor silentAudio=$on")
        if (session == null) return
        if (on) startSilentAudio() else stopSilentAudio()
    }

    /**
     * A silent [AudioTrack] in **static** mode ([AudioTrack.MODE_STATIC]), [AudioAttributes.USAGE_MEDIA],
     * **real zero volume** (`setVolume(0f)`), 8 kHz mono and a small buffer the HAL loops with
     * [AudioTrack.setLoopPoints] -- no writer thread, the cheapest way for the system to see an
     * active playback configuration for this uid (`dumpsys audio`), which is what makes MIUI treat
     * the session as "the one that is playing" and give it the media keys instead of an old
     * PendingIntent (field 2026-12-08). If MIUI discards a zero-volume track, the next iteration is
     * an inaudible very-low-amplitude signal before reaching for audio focus.
     */
    @Suppress("DEPRECATION")
    private fun startSilentAudio() {
        if (silentTrack != null) return
        runCatching {
            val sampleRate = 8_000
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(2_048)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            // Static: the whole buffer is written once and the HAL loops it forever (-1).
            track.write(ByteArray(minBuf), 0, minBuf)
            track.setVolume(0f)
            track.setLoopPoints(0, minBuf / 2, -1) // 16-bit mono: 2 bytes per frame
            track.play()
            silentTrack = track
            KoveLog.add("mando", "audio silencioso en marcha: USAGE_MEDIA · volumen 0 · static ${minBuf} B en bucle")
        }.onFailure { e ->
            KoveLog.add("mando", "audio silencioso rechazado: ${e.message}")
        }
    }

    private fun stopSilentAudio() {
        silentTrack?.let { t -> runCatching { t.stop(); t.release() } }
        silentTrack = null
    }

    /** Re-claim the media buttons. Called by the [keep] timer and the media poll. */
    fun reclaim() {
        session?.let { claim(it) }
    }

    fun stop() {
        handler?.removeCallbacks(keep)
        stopSilentAudio()
        try { session?.release() } catch (_: Exception) {}
        session = null
    }
}
