package es.penlopjo.kovenav.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.content.ContextCompat
import es.penlopjo.kovenav.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Todo T4.1 (P3b2): el servicio en primer plano (`dataSync`) que hace la descarga de una zona.
 * El zip puede llegar a 149 MB y el rider se guarda el móvil en el bolsillo: el trabajo va aquí,
 * con la notificación mostrando el progreso en MB, y cada resultado dice su línea de log (hard
 * rule 5 — la línea la dicen el descargador y el store; aquí sólo se pinta el progreso).
 *
 * **Una descarga cada vez**: un `start` repetido mientras hay una en marcha se ignora y lo dice.
 * Sin botón de cancelar por ahora: los timeouts (60 s sin datos) y la comprobación de espacio
 * resuelven los fallos realistas; si el rider necesita parar, puede forzar la app.
 *
 * Es pegamento Android (FGS + notificación): no se testea en JVM, como [es.penlopjo.kovenav.ride.SosService].
 */
class OfflineMapDownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    /** Sólo cambia cuando cambia el porcentaje (un chunk de 64 KB serían miles de `notify`). */
    private var lastPct = -1

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val slug = intent?.getStringExtra(EXTRA_SLUG)
        if (slug == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        startDownload(slug)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        job?.cancel()
        activeSlug.value = null
        scope.cancel()
        super.onDestroy()
    }

    private fun startDownload(slug: String) {
        if (job?.isActive == true) {
            KoveLog.add(TAG, "ya hay una descarga en marcha: espera a que termine")
            return
        }
        val name = OfflineZones.bySlug(slug)?.name ?: slug
        createChannel()
        lastPct = -1
        val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        val started = runCatching { startForeground(NOTIFICATION_ID, notification(name, 0, -1), type) }
        if (started.isFailure) {
            KoveLog.add(
                TAG,
                "el servicio de descarga no pudo entrar en primer plano: ${started.exceptionOrNull()?.message}",
            )
            stopSelf()
            return
        }
        activeSlug.value = slug
        job = scope.launch {
            OfflineMapDownloader.download(this@OfflineMapDownloadService, slug) { done, total ->
                notifyProgress(name, done, total)
            }
            // El resultado ya dijo su línea (el descargador y el store); aquí sólo se retira.
            activeSlug.value = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /** Refresca la notificación sólo cuando cambia el porcentaje entero. */
    private fun notifyProgress(name: String, done: Long, total: Long) {
        val pct = percentOf(done, total)
        if (pct == lastPct) return
        lastPct = pct
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(name, done, total))
    }

    private fun percentOf(done: Long, total: Long): Int =
        if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else 0

    private fun notification(name: String, done: Long, total: Long): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = if (total > 0) "$name · ${done / 1_048_576}/${total / 1_048_576} MB" else "$name · descargando…"
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("KoveNav · mapa offline")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentIntent(open)
            .setOngoing(true)
            .setProgress(100, percentOf(done, total), total <= 0)
            .build()
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "KoveNav · descargas de mapas",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Progreso de la descarga del mapa offline de la zona"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        private const val TAG = "mapas offline"
        private const val CHANNEL_ID = "kovenav_offline_maps"
        private const val NOTIFICATION_ID = 1004

        /** El slug de la zona a descargar (lo pone [start]). */
        const val EXTRA_SLUG = "slug"

        /** La zona que se está descargando ahora (null = ninguna). La lee la sección «Mapas
         *  offline» para pintar «descargando…» y no dejar pulsar dos veces la misma zona. */
        val activeSlug = MutableStateFlow<String?>(null)

        /** Arranca la descarga de [slug] (FGS `dataSync`). Lo llama la puerta de P4; llamarlo
         *  otra vez con una descarga en marcha se ignora (el servicio lo dice en el log). */
        fun start(context: Context, slug: String) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, OfflineMapDownloadService::class.java).apply {
                    putExtra(EXTRA_SLUG, slug)
                },
            )
        }
    }
}