package es.penlopjo.kovenav.mirror

import android.content.Context
import android.os.PowerManager
import es.penlopjo.kovenav.core.KoveLog

/**
 * Keeps the CPU awake while the phone screen is off (the mirroring, TCP sockets and
 * BLE heartbeats must keep running). A partial wake lock does not keep the screen on,
 * which is exactly what the bike wants: the phone is dark, the TFT shows the map.
 */
class CpuWakeLock(context: Context) {
    private val powerManager =
        context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val wakeLock = powerManager.newWakeLock(
        PowerManager.PARTIAL_WAKE_LOCK, "KoveNav::Mirror",
    )

    fun acquire() {
        if (!wakeLock.isHeld) {
            // Released explicitly at stopMirror; the timeout is a safety net so the
            // battery is never drained by a service that forgets to stop.
            wakeLock.acquire(4 * 60 * 60 * 1000L)
            KoveLog.add("Wake lock acquired")
        }
    }

    fun release() {
        if (wakeLock.isHeld) {
            wakeLock.release()
            KoveLog.add("Wake lock released")
        }
    }
}
