package es.penlopjo.kovenav.debug

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Sonda de depuración ONLY: ¿entrega datos reales `registerAudioPlaybackCallback`, y sigue
 * entregándolos con la pantalla apagada?
 *
 * La política de botones multimedia (`core/ClaimPolicy`) quiere ceder cuando otra app reproduce
 * música, y para eso lee el `usage` de las demás reproducciones. No está confirmado que
 * MIUI/Android entreguen los `audioAttributes` REALES de otras apps (desde Android 10 pueden
 * llegar anonimizados: usage/contentType UNKNOWN). Esta sonda escribe en
 * `files/logs/playback-probe.log`, en cada `onPlaybackConfigChanged`:
 *
 * - hora y estado de pantalla (`PowerManager.isInteractive`);
 * - `AudioManager.isMusicActive()` como referencia de respaldo;
 * - número de configuraciones y, de cada una: usage, contentType y flags — marcando si son
 *   reales o los UNKNOWN por defecto (anonimizada) —, el dispositivo de salida y el
 *   `toString()` crudo del reproductor (la API pública de `AudioPlaybackConfiguration` sólo
 *   expone atributos y dispositivo; el estado del reproductor y el tipo se ven en el volcado).
 *
 * El wake lock aísla la duda: con el proceso despierto, «ningún callback» significa que MIUI
 * los suprime de verdad, no que el doze haya congelado el proceso.
 *
 * Arranque: `adb shell am start-foreground-service -n
 * es.penlopjo.kovenav/.debug.PlaybackProbeService`; parada: `adb shell am stop-service
 * es.penlopjo.kovenav/.debug.PlaybackProbeService`. Sólo existe en la build de debug.
 */
class PlaybackProbeService : Service() {

    private val dateFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private var audioManager: AudioManager? = null
    private var powerManager: PowerManager? = null
    private var handlerThread: HandlerThread? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private lateinit var logFile: File

    private val probeCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            val screen = if (powerManager?.isInteractive == true) "ON" else "OFF"
            val music = audioManager?.isMusicActive == true
            val list = configs
            log("=== pantalla=$screen isMusicActive=$music configs=${list.size} ===")
            for (c in list) {
                val attr = c.audioAttributes
                val usage = attr?.usage ?: AudioAttributes.USAGE_UNKNOWN
                val content = attr?.contentType ?: AudioAttributes.CONTENT_TYPE_UNKNOWN
                val real = usage != AudioAttributes.USAGE_UNKNOWN ||
                    content != AudioAttributes.CONTENT_TYPE_UNKNOWN
                log(
                    "  attr: usage=${usageName(usage)}($usage) " +
                        "content=${contentName(content)}($content) " +
                        "flags=0x${(attr?.flags ?: 0).toString(16)} " +
                        (if (real) "REAL" else "DEFAULT/ANONIMIZADA"),
                )
                val dev = c.audioDeviceInfo
                log("  device: name='${dev?.productName}' type=${dev?.type} sink=${dev?.isSink}")
                log("  raw: $c")
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, buildNotification())
        logFile = File(getExternalFilesDir(null), "logs/playback-probe.log")
        logFile.parentFile?.mkdirs()
        log("=== sonda de reproducción iniciada ===")

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        powerManager = pm
        // Wake lock: si el doze congela el proceso, «ningún callback» sería ambiguo
        // (suprimido vs congelado). Con el lock, ningún callback = MIUI lo suprime de verdad.
        // Sin caducidad: la sesión de prueba puede durar más de 30 min; se libera en
        // onDestroy y, si MIUI mata el proceso, el lock se libera con él.
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KoveNav:PlaybackProbe")
            .apply { acquire() }

        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager = am
        val thread = HandlerThread("playback-probe").also { it.start() }
        handlerThread = thread
        am.registerAudioPlaybackCallback(probeCallback, Handler(thread.looper))
        log("callback registrado; esperando cambios de reproducción")
    }

    private fun log(line: String) {
        val stamp = dateFormat.format(Date())
        runCatching { logFile.appendText("$stamp $line\n") }
            .onFailure { android.util.Log.w("PlaybackProbe", "no se pudo escribir el log", it) }
    }

    @Suppress("DEPRECATION")
    private fun usageName(usage: Int) = when (usage) {
        AudioAttributes.USAGE_UNKNOWN -> "UNKNOWN"
        AudioAttributes.USAGE_MEDIA -> "MEDIA"
        AudioAttributes.USAGE_VOICE_COMMUNICATION -> "VOICE_COMM"
        AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE -> "NAV_GUIDANCE"
        AudioAttributes.USAGE_ASSISTANCE_SONIFICATION -> "SONIFICATION"
        AudioAttributes.USAGE_GAME -> "GAME"
        AudioAttributes.USAGE_ALARM -> "ALARM"
        AudioAttributes.USAGE_NOTIFICATION_RINGTONE -> "NOTIF_RINGTONE"
        else -> "OTHER"
    }

    @Suppress("DEPRECATION")
    private fun contentName(content: Int) = when (content) {
        AudioAttributes.CONTENT_TYPE_UNKNOWN -> "UNKNOWN"
        AudioAttributes.CONTENT_TYPE_MUSIC -> "MUSIC"
        AudioAttributes.CONTENT_TYPE_SPEECH -> "SPEECH"
        AudioAttributes.CONTENT_TYPE_MOVIE -> "MOVIE"
        AudioAttributes.CONTENT_TYPE_SONIFICATION -> "SONIFICATION"
        else -> "OTHER"
    }

    private fun buildNotification(): Notification {
        val channel = "playback_probe"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, "Sonda de reproducción", NotificationManager.IMPORTANCE_LOW),
        )
        return Notification.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode)
            .setContentTitle("Sonda de reproducción (debug)")
            .setContentText("Grabando files/logs/playback-probe.log")
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        runCatching { audioManager?.unregisterAudioPlaybackCallback(probeCallback) }
        handlerThread?.quitSafely()
        handlerThread = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        log("=== sonda de reproducción parada ===")
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 7812
    }
}