package es.penlopjo.kovenav

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import es.penlopjo.kovenav.debug.MapTilesProbeActivity
import es.penlopjo.kovenav.debug.MapTilesProbeService
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue

internal object MapVideoScreenOffProbe {
    fun verify(
        context: Context, frame: Bitmap, mapHeight: Int,
        refresh: (() -> Pair<Bitmap, Int>)? = null, live: Boolean = false,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val power = context.getSystemService(PowerManager::class.java)
        val activity = instrumentation.startActivitySync(
            Intent(context, MapTilesProbeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as MapTilesProbeActivity
        val service = Intent(context, MapTilesProbeService::class.java)
        MapTilesProbeService.started = CountDownLatch(1)
        try {
            instrumentation.runOnMainSync {
                activity.allowScreenOff()
                context.startForegroundService(service)
            }
            assertTrue("Probe service did not start", MapTilesProbeService.started.await(10, TimeUnit.SECONDS))
            Log.i("MapTilesProbe", "screen-off pump waiting for display timeout")
            val deadline = SystemClock.elapsedRealtime() + 120_000
            while (power.isInteractive && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(500)
            assertTrue("The display did not turn off", !power.isInteractive)
            Log.i("MapTilesProbe", "screen-off pump entered non-interactive state")
            if (live) {
                MapVideoLivePumpProbe.verify(context, frame, mapHeight, requireNotNull(refresh))
                assertTrue("The display woke before the probe finished", !power.isInteractive)
                Log.i("MapTilesProbe", "screen-off live pump completed while non-interactive")
                return
            }
            val refreshed = refresh?.let {
                assertTrue("The display woke before the map request", !power.isInteractive)
                val result = it()
                var accepted = false
                try {
                    assertTrue("The display woke during the map request", !power.isInteractive)
                    Log.i("MapTilesProbe", "screen-off refreshed viewport composed while non-interactive")
                    accepted = true
                    result
                } finally {
                    if (!accepted) result.first.recycle()
                }
            }
            try {
                MapVideoPumpProbe.verify(
                    context, refreshed?.first ?: frame, refreshed?.second ?: mapHeight, screenOff = true,
                )
            } finally {
                refreshed?.first?.recycle()
            }
            assertTrue("The display woke before the probe finished", !power.isInteractive)
            Log.i("MapTilesProbe", "screen-off pump completed while non-interactive")
        } finally {
            context.stopService(service)
            instrumentation.runOnMainSync { activity.finish() }
            instrumentation.waitForIdleSync()
        }
    }
}
