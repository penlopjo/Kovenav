package es.penlopjo.kovenav.kove

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.preference.PreferenceManager
import es.penlopjo.kovenav.MainActivity
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.nav.NavDestination
import es.penlopjo.kovenav.ui.coordPin
import es.penlopjo.kovenav.ui.isManualPin
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The QXS-001 handlebar remote: 4 direction keys (click / long click) and a centre key
 * (click / double click / long click). It pairs as a **Bluetooth HID keyboard**, so
 * Android delivers its presses as `KeyEvent` to [KoveAccessibilityService.onKeyEvent] —
 * which is why the presses work with any app in front, not only with KoveNav visible.
 *
 * The presses act on the same rule as the Kove handlebar keys (see [HandlebarKeyManager]):
 * zoom and centre key go to whoever owns the camera, so the rider sees the effect on the
 * bike screen whether the phone is awake in the hand or sleeping in the pocket.
 *
 * ## Finding the key codes of a real unit
 *
 * Every HID remote sends its own codes (the centre key of some units is ENTER, of others
 * DPAD_CENTER, MEDIA_PLAY_PAUSE or even SPACE). A press of a code that is not in [keyOf]
 * is logged once as `mando: tecla sin mapear: código N`, so the mapping of a unit is
 * completed from the log the rider shares from the phone alone: no cable, no `getevent`.
 */
object RemoteControlManager {

    /** A press held at least this long is a long click. */
    const val LONG_MS = 550L

    /** Gap that makes two presses of the centre key a double click. The single click is
     *  delayed this long so the second press can be recognized; it is below the double
     *  click gap of the QXS-001 and below [LONG_MS], so a long press never fires a click
     *  first. */
    const val DOUBLE_MS = 350L

    /** A long click zooms several steps at once, not one. */
    const val ZOOM_STEPS = 4

    /** Which physical key a key code is. */
    enum class Key { UP, DOWN, LEFT, RIGHT, CENTER }

    /** The 11 actions of the remote. */
    enum class Action(val label: String, val desc: String) {
        UP_CLICK("▲ click", "zoom +1"),
        UP_LONG("▲ long", "zoom +4"),
        DOWN_CLICK("▼ click", "zoom -1"),
        DOWN_LONG("▼ long", "zoom -4"),
        LEFT_CLICK("◀ click", "panel de capas 🗺"),
        LEFT_LONG("◀ long", "estilo nocturno"),
        RIGHT_CLICK("▶ click", "chips de paradas 📍"),
        RIGHT_LONG("▶ long", "capa de tráfico"),
        CENTER_CLICK("● click", "centrarse en el usuario"),
        CENTER_DOUBLE("● doble click", "encuadrar la ruta"),
        CENTER_LONG("● long", "guiar / parar la navegación"),
    }

    /** Key codes the unit is known to send. The centre key of these HID remotes is
     *  ENTER, DPAD_CENTER, MEDIA_PLAY_PAUSE (the "shutter" key) or SPACE. */
    private val keyOf = mapOf(
        KeyEvent.KEYCODE_DPAD_UP to Key.UP,
        KeyEvent.KEYCODE_DPAD_DOWN to Key.DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT to Key.LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT to Key.RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER to Key.CENTER,
        KeyEvent.KEYCODE_ENTER to Key.CENTER,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to Key.CENTER,
        KeyEvent.KEYCODE_MEDIA_PLAY to Key.CENTER,
        KeyEvent.KEYCODE_SPACE to Key.CENTER,
    )

    private val listeners = CopyOnWriteArraySet<(Action) -> Unit>()
    private val unmapped = mutableSetOf<Int>()
    private var app: Context? = null

    /** The main-thread post of the click / long / double timers. Nullable and guarded as
     *  in [KoveLog]: a JVM unit test has no main looper, and the object must survive so
     *  the key code mapping can be tested there. */
    private val handler: Handler? = runCatching { Handler(Looper.getMainLooper()) }.getOrNull()

    private var pressed: Key? = null
    private var downAt = 0L
    private var longFired = false
    private var centerPending: Runnable? = null

    /** The long-click timer, for units that send no key repeats. */
    private val longRunnable = Runnable {
        val key = pressed
        if (key != null && !longFired) {
            longFired = true
            fire(longOf(key))
        }
    }

    /** Called by the accessibility service, so the night-mode toggle can persist. */
    fun init(context: Context) {
        app = context.applicationContext
    }

    fun addListener(block: (Action) -> Unit) = listeners.add(block)

    fun removeListener(block: (Action) -> Unit) = listeners.remove(block)

    /** One key event of the remote. Returns true when consumed, so the DPAD presses do
     *  not scroll the UI of whatever app is in front (music, the dialer). */
    fun onKey(event: KeyEvent): Boolean {
        val key = keyOf[event.keyCode]
        if (key == null) {
            // Once per code, not once per repeat: the rider presses every button once and
            // the log shows the codes, which is the mapping table to complete.
            if (event.repeatCount == 0 && unmapped.add(event.keyCode)) {
                KoveLog.add(
                    "mando",
                    "tecla sin mapear: código ${event.keyCode} " +
                        "(${KeyEvent.keyCodeToString(event.keyCode)})",
                )
            }
            return false
        }
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> onDown(key)
            KeyEvent.ACTION_UP -> onUp(key)
            else -> false
        }
    }

    private fun onDown(key: Key): Boolean {
        // Key repeats arrive as ACTION_DOWN with repeatCount > 0: the long press is decided
        // by the time held, so a repeat must not restart the timer.
        if (pressed != key) {
            pressed = key
            downAt = SystemClock.elapsedRealtime()
            longFired = false
            handler?.removeCallbacks(longRunnable)
            handler?.postDelayed(longRunnable, LONG_MS)
        }
        return true
    }

    private fun onUp(key: Key): Boolean {
        handler?.removeCallbacks(longRunnable)
        pressed = null
        if (longFired) {
            longFired = false
            return true
        }
        if (SystemClock.elapsedRealtime() - downAt >= LONG_MS) return true
        if (key != Key.CENTER) {
            fire(shortOf(key))
            return true
        }
        // The centre key is the only one with a double click, so its single click waits
        // DOUBLE_MS: a second press inside that window answers the pair as one double.
        val pending = centerPending
        if (pending != null) {
            handler?.removeCallbacks(pending)
            centerPending = null
            fire(Action.CENTER_DOUBLE)
            return true
        }
        val click = Runnable {
            centerPending = null
            fire(Action.CENTER_CLICK)
        }
        centerPending = click
        handler?.postDelayed(click, DOUBLE_MS)
        return true
    }

    private fun shortOf(key: Key) = when (key) {
        Key.UP -> Action.UP_CLICK
        Key.DOWN -> Action.DOWN_CLICK
        Key.LEFT -> Action.LEFT_CLICK
        Key.RIGHT -> Action.RIGHT_CLICK
        Key.CENTER -> Action.CENTER_CLICK
    }

    private fun longOf(key: Key) = when (key) {
        Key.UP -> Action.UP_LONG
        Key.DOWN -> Action.DOWN_LONG
        Key.LEFT -> Action.LEFT_LONG
        Key.RIGHT -> Action.RIGHT_LONG
        Key.CENTER -> Action.CENTER_LONG
    }

    private fun fire(action: Action) {
        KoveLog.add("mando", "QXS-001 ${action.label} → ${action.desc}")
        listeners.forEach { l ->
            runCatching { l(action) }.onFailure { e ->
                KoveLog.add("mando", "${action.label} falló: ${e.message}")
            }
        }
        runCatching { apply(action) }.onFailure { e ->
            KoveLog.add("mando", "${action.label} no se aplicó: ${e.message}")
        }
        // Last, because the delegated keys write `KoveState.handlebarKey` inside
        // [HandlebarKeyManager.dispatch] and the phone UI should show the remote name
        // (▲, ●) of the press, not the internal key name.
        KoveState.handlebarKey.value = "mando ${action.label} → ${action.desc}"
    }

    /** Applies an action. Zoom and centre go through [HandlebarKeyManager], so the phone
     *  that owns the camera and the panel that owns it when the phone sleeps keep one
     *  single rule, and the ENTER listener of the guidance mute is reused. */
    private fun apply(action: Action) {
        when (action) {
            Action.UP_CLICK -> HandlebarKeyManager.dispatch(HandlebarKey.UP)
            Action.UP_LONG -> HandlebarKeyManager.dispatch(HandlebarKey.UP, ZOOM_STEPS)
            Action.DOWN_CLICK -> HandlebarKeyManager.dispatch(HandlebarKey.DOWN)
            Action.DOWN_LONG -> HandlebarKeyManager.dispatch(HandlebarKey.DOWN, ZOOM_STEPS)
            Action.CENTER_CLICK -> HandlebarKeyManager.dispatch(HandlebarKey.ENTER)
            Action.CENTER_DOUBLE -> HandlebarKeyManager.dispatch(HandlebarKey.ESC)
            Action.CENTER_LONG -> toggleNavigation()
            Action.LEFT_CLICK -> toggle(KoveState.layersOpen, "panel de capas")
            Action.RIGHT_CLICK -> toggle(KoveState.poisOpen, "chips de paradas")
            Action.RIGHT_LONG -> toggle(KoveState.trafficEnabled, "capa de tráfico")
            Action.LEFT_LONG -> toggleNight()
        }
    }

    /** `●` long: start guidance with the stops of the route card, stop it when it runs. */
    private fun toggleNavigation() {
        val nav = KoveRuntime.nav
        if (KoveState.navRunning.value) {
            nav?.stopNavigation()
            KoveLog.add("mando", "navegación parada")
            return
        }
        val route = KoveRuntime.route.value
        if (route.isEmpty()) {
            KoveLog.add("mando", "no hay ruta: elige destinos en la pill antes de guiar")
            return
        }
        nav?.navigate(
            route.map {
                NavDestination(
                    title = it.primary,
                    placeId = if (it.isManualPin()) null else it.placeId,
                    latLng = it.coordPin(),
                )
            },
            simulate = false,
            speedKmh = 60f,
        )
        KoveLog.add("mando", "guiando ${route.size} waypoint(s) desde el mando")
    }

    private fun toggle(state: MutableStateFlow<Boolean>, name: String) {
        val on = !state.value
        state.value = on
        KoveLog.add("mando", "$name ${if (on) "abierta" else "cerrada"}")
    }

    /** Night style, persisted with the same key the phone chip uses, so the rider's choice
     *  survives an app restart. */
    private fun toggleNight() {
        val on = !KoveState.nightMode.value
        KoveState.nightMode.value = on
        app?.let {
            PreferenceManager.getDefaultSharedPreferences(it)
                .edit().putBoolean(MainActivity.KEY_NIGHT, on).apply()
        }
        KoveLog.add("mando", "estilo de mapa ${if (on) "nocturno" else "diurno"}")
    }
}
