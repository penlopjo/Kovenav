package es.penlopjo.kovenav.debug

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import java.util.concurrent.CountDownLatch

class MapTilesProbeService : Service() {
    companion object {
        @Volatile
        var started = CountDownLatch(1)
    }

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        val channel = "map_tiles_probe"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, "Prueba de mapa", NotificationManager.IMPORTANCE_LOW),
        )
        val notification = Notification.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_menu_mapmode)
            .setContentTitle("Prueba local de mapa")
            .setContentText("Comprobando la pantalla apagada")
            .build()
        startForeground(7811, notification)
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KoveNav:MapTilesProbe")
            .apply { acquire(180_000L) }
        started.countDown()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }
}
