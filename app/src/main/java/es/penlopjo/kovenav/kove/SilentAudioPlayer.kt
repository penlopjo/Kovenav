package es.penlopjo.kovenav.kove

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import es.penlopjo.kovenav.core.KoveLog

/**
 * A silent `AudioTrack` that makes the phone see KoveNav as an active media player.
 *
 * Field evidence (`tmp/field/2026-12-08-teclas-pantalla-apagada/`): with the screen off,
 * HyperOS sent the QXS-001 media keys to the "last known PendingIntent" (YouTube), because a
 * media session with no real playback is not eligible to own the buttons. Playing a silent
 * track with real audio attributes (`USAGE_MEDIA`, zero volume) made the session eligible
 * again: `dumpsys media_session` went from `Media button session is null` to
 * `Media button session is es.penlopjo.kovenav/...`, and 6 of 6 key presses were delivered.
 *
 * The track is silent twice over -- an all-zero buffer plus `setVolume(0f)` (client volume) --
 * so it never alters the rider's mix or call audio. It runs in `MODE_STATIC` with infinite
 * loop points, so no writer thread is needed.
 */
object SilentAudioPlayer {

    /** Low rate: the buffer is silence; the rate only has to be enough to look like a player. */
    private const val SAMPLE_RATE = 8_000

    private var track: AudioTrack? = null

    /** Whether the silent track is running right now. */
    val isRunning: Boolean get() = track != null

    /** Start the silent track. No-op when already running or when the buffer cannot be made. */
    @Synchronized
    fun start(context: Context) {
        if (track != null) return
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) {
            KoveLog.add("mando", "pista silenciosa: buffer invalido ($minBuf), no arranca")
            return
        }
        track = try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val fmt = AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build()
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(fmt)
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
                .also { t ->
                    t.write(ByteArray(minBuf), 0, minBuf) // all-zero buffer = silence
                    t.setVolume(0f) // real client volume zero
                    t.setLoopPoints(0, minBuf / 2, -1) // loop forever, no writer thread
                    t.play()
                }
        } catch (e: Exception) {
            KoveLog.add("mando", "pista silenciosa: no se pudo crear (${e.message})")
            null
        }
        if (track != null) {
            KoveLog.add("mando", "pista silenciosa: encendida (USAGE_MEDIA, volumen 0)")
        }
    }

    /** Stop and release the silent track. No-op when not running. */
    @Synchronized
    fun stop() {
        val t = track ?: return
        track = null
        try {
            t.stop()
            t.release() // release, never leave the track hanging
        } catch (_: Exception) {
        }
        KoveLog.add("mando", "pista silenciosa: parada y liberada")
    }
}

/**
 * Persistence of the silent-track switch. The default is ON: it is field-verified that a
 * session with a silent track owns the media buttons with the screen off. The rider can turn
 * it off from settings if some phone/intercom misbehaves, without recompiling.
 */
object SilentAudioPrefs {
    const val KEY = "silent_audio_track"

    /** Default ON, pinned by `SilentAudioPrefsTest` so nobody flips it by accident. */
    const val DEFAULT_ON = true

    /** Pure resolution: the stored value, or the default when nothing was stored. */
    fun resolve(stored: Boolean?): Boolean = stored ?: DEFAULT_ON

    fun enabled(context: Context): Boolean {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val stored: Boolean? = if (prefs.contains(KEY)) prefs.getBoolean(KEY, DEFAULT_ON) else null
        return resolve(stored)
    }

    fun setEnabled(context: Context, on: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit { putBoolean(KEY, on) }
    }
}