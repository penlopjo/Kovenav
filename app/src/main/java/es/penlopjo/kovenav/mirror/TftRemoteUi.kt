package es.penlopjo.kovenav.mirror

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.escapePanels
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.kove.RemoteControlManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * `RemoteUiScreen("tft")`: the Kove panel window as a **screen of the ring**.
 *
 * The phone screen is namespaced by `RemoteUiScreen("main")` and `RemoteUiScreen("map")`
 * (the Compose wrapper in `ui/RemoteUiCompose.kt`), and the ring the remote moves is drawn on
 * the control those compositions register. The panel window is a plain view tree, so its
 * controls register from the view tree itself (see [PanelRing.syncRing]) under
 * [RemoteUiFocus.OWNER_TFT], with the key each phone control carries.
 *
 * This is the door that changes **who commands**:
 *
 * - **the phone screen awake** — the activity in front is the active owner (`map`/`main`),
 *   ▲▼◀▶ walk the phone's measured bounds and `●` fires the phone's action. The ring is
 *   **sent to the map as well**: the panel paints the ring on its own chip of the same key, so
 *   the rider reads the same ring on the bike screen while they look at the phone.
 * - **the phone asleep** (screen off, in the pocket) — the panel takes the ring: the phone
 *   activity is stopped and its controls leave the list, the panel's controls are the list, and
 *   `●` runs the panel's press ([TftUiOps]). The camera is the panel's own camera
 *   ([CameraMirror.OWNER_PANEL]), so the zoom and the framing the rider makes on the bike screen
 *   is what the phone adopts when it wakes.
 *
 * The screen is watched with `ACTION_SCREEN_ON` / `ACTION_SCREEN_OFF`, not with the activity
 * lifecycle: the rider sleeps the phone by letting the screen go off, and the activity that is
 * stopped does not know whether the screen is on. [KoveState.phoneAwake] is the state the
 * camera mirror uses for the same rule, so one flag answers for both.
 */
class TftRemoteUi(
    /** The owner string this window answers with (see [RemoteUiFocus.OWNER_TFT]). */
    private val owner: String = RemoteUiFocus.OWNER_TFT,
    private val overlay: TftPanelOverlay,
    private val scope: CoroutineScope,
    private val ctx: Context,
) {

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val on = intent?.action == Intent.ACTION_SCREEN_ON
            KoveState.phoneAwake.value = on
            gate(quiet = false)
        }
    }

    /**
     * The owner gate: the panel takes the ring when the phone sleeps, and gives it back to the
     * phone activity that is in front when it wakes (the activity answers its own owner in
     * `onResume`, so this gate does not write the phone's owner).
     *
     * The UI mirror is **not** a condition: `UI en TFT` off closes the phone's planning cards, and
     * the tile column plus the panels of the top slot stay on the bike screen (see
     * [TftPanelOverlay.renderTiles]), so the rider with the phone in the pocket keeps doors to walk,
     * and `🗺` is the door of this very chip.
     */
    private fun gate(quiet: Boolean = true, full: Boolean = true) {
        val awake = KoveState.phoneAwake.value
        if (!awake && RemoteUiFocus.activeOwner.value != owner) {
            RemoteUiFocus.activeOwner.value = owner
            RemoteUiFocus.normalize()
            if (!quiet) {
                KoveLog.add(
                    "mando",
                    "pantalla apagada: el anillo anda por la TFT y ● acciona en la TFT",
                )
            }
        }
        // **La puerta se oye, y se cuenta.** El banco contaba `full gate` en 1523 frames
        // (`tmp/bench/2026-11-27-bank25/`) por la etiqueta persistente, y no sabía cuántas veces se disparaba
        // la gate. La línea va con el contador, dedupe de 1 s.
        gateRuns++
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastGateLogAt > 1000L) {
            lastGateLogAt = now
            KoveLog.add("pintado", "gate · full=$full · $gateRuns disparos en el ultimo segundo")
            gateRuns = 0
        }
        // **La puerta pinta el anillo, no la panel entera.** Cambiar el dueño mueve el anillo y su palabra:
        // el rect del anillo ([PanelRing.invalidateRingRect]). La panel entera se paga cuando el espejo de
        // la UI cambia (`UI en TFT`), porque ahí sí se van contenedores de la pantalla de la bici.
        if (full) overlay.invalidateTagged("gate") else overlay.ring.invalidateRingRect()
    }

    private var gateRuns = 0
    private var lastGateLogAt = 0L

    fun start() {
        ctx.registerReceiver(screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        })
        // `● doble` on the bike screen: the panel draws the layers panel and the POI UI from the
        // same Flows the phone draws, so the same ladder closes them on the TFT (see
        // [KoveState.escapePanels]). The panel has **no root**: it is an overlay window, not a
        // screen you go back from, so at the root the door answers false and the log says that
        // there is nothing to close, instead of being silent.
        RemoteUiFocus.registerEscape(owner) { KoveState.escapePanels("la TFT") }
        scope.launch { KoveState.phoneAwake.collect { gate() } }
        scope.launch { KoveState.tftUiMirror.collect { gate() } }
        scope.launch { RemoteUiFocus.activeOwner.collect { gate(full = false) } }
        // **El foco mueve el anillo, no la panel entera.** `focused` cambia cuando el anillo pasa de fila o
        // se normaliza a una clave viva; lo que se repinta es el anillo con su palabra y su página
        // ([PanelRing.invalidateRingRect]), y la línea lo nombra `focus-anillo`.
        scope.launch { RemoteUiFocus.focused.collect { overlay.ring.invalidateRingRect() } }
        scope.launch { RemoteControlManager.mode.collect { overlay.invalidateTagged("mode") } }
        KoveLog.add("TFT", "RemoteUiScreen(\"tft\"): los controles de la TFT entran en el anillo")
    }

    fun close() {
        runCatching { ctx.unregisterReceiver(screen) }
        // The window is gone: its doors go out with it, so `● doble` cannot close a panel of a
        // screen that is not there.
        RemoteUiFocus.unregisterEscape(owner)
        // The window is gone: its controls leave the ring, so `●` cannot press a chip of a
        // screen that is not there.
        RemoteUiFocus.dropOwner(owner)
        if (RemoteUiFocus.activeOwner.value == owner) {
            RemoteUiFocus.activeOwner.value = ""
        }
    }
}

/**
 * The panel-side sibling of the Compose `RemoteUiScreen(owner)`: the owner string is the same
 * idea (the screen whose controls the ring walks), and the view tree of the panel registers
 * its controls with the keys the phone controls carry.
 */
fun RemoteUiScreen(owner: String, overlay: TftPanelOverlay, ctx: Context, scope: CoroutineScope): TftRemoteUi {
    val ui = TftRemoteUi(owner, overlay, scope, ctx)
    ui.start()
    return ui
}
