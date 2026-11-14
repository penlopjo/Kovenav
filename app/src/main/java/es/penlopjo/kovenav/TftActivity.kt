package es.penlopjo.kovenav

import android.content.Intent
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState

/**
 * Shell of the panel the Kove TFT shows: a thin status strip on the phone screen.
 *
 * It **owns nothing**. The map is an overlay window on the virtual display the app owns
 * (see [es.penlopjo.kovenav.mirror.TftWindow]), created and destroyed by
 * [es.penlopjo.kovenav.mirror.MirrorService]. This activity only forwards its lifecycle
 * to the panel, because the Navigation SDK wants the NavView transitions driven by an
 * Activity (start/resume), and the panel is idempotent about them, so the shell can be
 * destroyed at any time without taking the TFT screen with it.
 *
 * Why the panel is NOT owned here (field log, Xiaomi · Android 16): with
 * `singleInstance` + `excludeFromRecents` + `taskAffinity=".tft"`, the system destroyed
 * the shell seconds after the rider went back to the phone UI — `shell onStop` at
 * 22:19:14, `ventana del mapa cerrada` at 22:19:15, `frames` frozen at 59,
 * `bytes=0KB` for the rest of the ride. The virtual display had no window, so there was
 * nothing to encode and the TFT stayed black.
 *
 * Launching this activity on the virtual display was rejected by the system
 * ("Permission Denial … launchDisplayId=91" in the app log), so the panel cannot be an
 * activity on that display.
 */
class TftActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // The shell watches the link and closes itself. The service used to send an
        // ACTION_FINISH intent to bring it to the front and finish it, which is a
        // background activity launch: every «Desconectar» showed the shell on the phone
        // screen. Same Flow, no activity launch, no visible jump.
        lifecycleScope.launch {
            KoveState.serviceRunning.collect { running ->
                if (!running) {
                    KoveLog.add("TFT", "mirroring parado: el shell se cierra solo")
                    finish()
                }
            }
        }

        val panel = KoveRuntime.panel
        if (panel == null) {
            KoveLog.add("TFT", "shell vacío: no hay display TFT (el mirroring no está activo)")
            setContentView(shell("KoveNav: sin display de la TFT (el mirroring no está activo)"))
            return
        }
        KoveLog.add("TFT", "shell onCreate · panel en ${panel.describe()}")
        setContentView(shell("KoveNav enviando el mapa a la TFT · ${panel.describe()}"))
    }

    /**
     * Restarting mirroring lands here, not in `onCreate`: each session creates a **new**
     * virtual display, and the service rebuilds the panel on it (see
     * `MirrorService.startMirror`). The shell only re-forwards the transitions the new
     * panel needs; closing the window here is what left the TFT black.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val panel = KoveRuntime.panel ?: return
        KoveLog.add("TFT", "shell reutilizado · panel en ${panel.describe()}")
        panel.start()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) panel.resume()
    }

    /** The activity's own window on the phone screen: one status line. */
    private fun shell(text: String): FrameLayout = FrameLayout(this).apply {
        val label = TextView(this@TftActivity)
        label.text = text
        label.setPadding(24, 24, 24, 24)
        addView(label)
    }

    override fun onStart() {
        super.onStart()
        KoveLog.add("TFT", "shell onStart")
        KoveRuntime.panel?.start()
    }

    override fun onResume() {
        super.onResume()
        KoveLog.add("TFT", "shell onResume")
        KoveRuntime.panel?.resume()
    }

    override fun onPause() {
        KoveLog.add("TFT", "shell onPause")
        super.onPause()
        // The panel is NOT paused here: the map must keep drawing on the virtual
        // display while the rider uses the phone UI, and the encoder only emits frames
        // for content that is being rendered. Pausing the NavView froze the stream
        // (frames=0) and the TFT stayed on "connecting".
    }

    override fun onStop() {
        KoveLog.add("TFT", "shell onStop")
        super.onStop()
        // Same reason as onPause, and the same as onDestroy below: the panel belongs to
        // the service. The system is free to destroy this shell when it goes to the
        // background (it is `excludeFromRecents` in its own task), and that must not
        // take the TFT map with it.
    }

    override fun onSaveInstanceState(outState: Bundle) {
        KoveRuntime.panel?.save(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        // The panel survives: it lives in the mirroring service.
        KoveLog.add("TFT", "shell destruido: el panel de la TFT sigue vivo en el servicio")
        super.onDestroy()
    }
}
