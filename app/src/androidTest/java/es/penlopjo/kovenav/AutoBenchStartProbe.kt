package es.penlopjo.kovenav

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Desk door of the standalone Android Auto session without the bike. The `DEBUG_TFT` broadcast is
 * vetoed by the platform (`Background execution not allowed`) and `MirrorService` is not exported,
 * so the bench cannot be started from `adb shell am broadcast` / `am start-service`. Instrumentation
 * runs inside the app, where `startForegroundService` is allowed once the app is in the foreground
 * (the same rule [KoveRuntime.startMirror] documents). Launch an activity first, then ask for the
 * painted path; the standalone gate dials 5277 on its own from the service ticker.
 *
 * Run with: `am instrument -e autoBenchStart true -e class
 * es.penlopjo.kovenav.AutoBenchStartProbe -w es.penlopjo.kovenav.test/androidx.test.runner.AndroidJUnitRunner`
 */
@RunWith(AndroidJUnit4::class)
class AutoBenchStartProbe {

    @Test
    fun startBenchMirror() {
        assumeTrue(
            "Set -e autoBenchStart true to run the bench starter",
            InstrumentationRegistry.getArguments().getString("autoBenchStart") == "true",
        )
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext

        // A foreground app may start a foreground service; a background one may not. Bring the app
        // to the front the way a finger tap would before asking for the mirror.
        instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )

        instrumentation.runOnMainSync {
            KoveRuntime.startMirror(context, "", "", benchPaint = true)
        }

        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline && !KoveState.serviceRunning.value) {
            Thread.sleep(200)
        }
        assertTrue("MirrorService did not reach foreground", KoveState.serviceRunning.value)

        // Hold the process while the standalone gate (5 s tick) dials and the session comes up, so
        // the bench can be observed from the desk. The service is a foreground service; this window
        // only keeps the instrumentation (and with it the process) alive long enough to watch.
        val keepAlive = System.currentTimeMillis() + 240_000
        while (System.currentTimeMillis() < keepAlive) {
            assertTrue("MirrorService dropped while the bench was up", KoveState.serviceRunning.value)
            Thread.sleep(500)
        }
    }
}