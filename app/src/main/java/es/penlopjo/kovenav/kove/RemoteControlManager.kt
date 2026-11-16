package es.penlopjo.kovenav.kove

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RouteOps
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The QXS-001 handlebar remote, measured on a real unit with
 * `adb shell getevent -l -t /dev/input/event6` ("QXS-001 Keyboard").
 *
 * It sends **media keys, volume keys and the power key**, so the key codes are:
 *
 * | Button | Events the unit sends |
 * |---|---|
 * | ▲ click | `KEY_VOLUMEUP` (one down/up pair) |
 * | ▲ long | `KEY_VOLUMEUP` repeated every ~155 ms: a long press is a **stream of short
 * presses**, not a held key, so it becomes fast zoom, not one big zoom |
 * | ▼ click / long | `KEY_VOLUMEDOWN`, same auto-repeat behaviour |
 * | ◀ click | `KEY_PREVIOUSSONG` |
 * | ▶ click | `KEY_NEXTSONG` |
 * | ◀ long, ▶ long | `KEY_POWER` held ~2 s (the unit has no separate long code) |
 * | ● click | `KEY_PLAYPAUSE` held ~1 ms |
 * | ● double | dos pares down/up de `KEY_PLAYPAUSE`, **con una pausa clara entre ellos**: el
 * firmware traga la segunda pulsación de un doble rápido, así que el doble se lee como dos
 * pulsaciones cortas de ● que caen dentro de [DOUBLE_MS] → **escape de la pantalla** (see
 * [RemoteUiFocus.escape]) |
 * | ● long | `KEY_PLAYPAUSE` held ~2 s |
 *
 * The presses reach us through [QxsMediaRemote] (a `MediaSession`), because media, volume
 * and power keys are intercepted by the phone policy before they get to any app window.
 * ▲▼ arrive as volume directions, not as key events, so [onVolumeDirection] is their door.
 *
 * ## Two modes
 *
 * `● long` switches between [Mode.MAP] (the camera: zoom, centred, layers, navigation)
 * and [Mode.UI] (the ring of controls in [RemoteUiFocus]: ▲▼◀▶ move the ring, `●` runs the
 * ringed control). `KEY_POWER` (any direction key held) guides or stops navigation in both
 * modes, which is the useful answer to a key no app can swallow.
 *
 * ## Escape
 *
 * `● doble` is the arrow atrás: it closes **one level of the screen the rider is looking at**
 * (the layers panel, the POI UI, the sub-screen of the menu, the map preview). The doors live
 * with the screens that own their levels (see the escape door of [RemoteUiFocus]), so `main`,
 * `map` and the TFT panel answer the same press in their own way, and the root of each answers
 * in the log instead of being silent.
 *
 * The default is [Mode.UI]: with gloves on, the ring is what the rider uses (the pill, the
 * results, the route card), and the zoom lives inside the ring as the `+` / `−` tiles. The
 * switch is announced with a toast on the phone, **on the press** (see [switchMode]), not on
 * composition.
 */
object RemoteControlManager {

    /** A press held at least this long is a long click. The unit holds its long keys ~2 s,
     *  and its auto-repeat stream is 155 ms per press, so 550 ms is safely between both. */
    const val LONG_MS = 550L

    /** The window of `● doble`: two short presses of `●` released inside this time are the
     *  escape, not two presses of the ring (see [centerDouble]).
     *
     *  The single press of `●` is **delayed** by this time, so a doble does not press the
     *  ringed control and then close the card it has just opened. 350 ms is the pause the rider
     *  can make with gloves on, and it reads as the normal latency of a press: the firmware
     *  traga los pulsos que llegan más rápido, así que un doble más cerrado no es medible.
     */
    const val DOUBLE_MS = 350L

    /** The volume directions `android.media.VolumeProvider.onAdjustVolume` sends. The
     *  framework has no named constants for them (only `-1` lower, `1` higher, `0` mute), so
     *  the names live here, next to the mapping that uses them. */
    const val DIR_LOWER = -1
    const val DIR_HIGHER = 1
    const val DIR_MUTE = 0

    enum class Mode { MAP, UI }

    /** Which physical key a key code is. */
    enum class Key { UP, DOWN, LEFT, RIGHT, CENTER, POWER }

    /** The actions of the remote. Only 8 channels exist on this unit: 4 short keys, the
     *  held `●`, the held direction key (= power), the `●` doble, and the auto-repeat streams. */
    enum class Action(val label: String, val desc: String) {
        // ▲▼ mean two things, and the log line has to say both: in modo mapa they are the
        // zoom; in modo UI they are the ring (the rider reads this log in the field, and
        // needs to know which mode answered). In modo mapa with `✥` pan mode they are the
        // **paneo** of the camera, which is the only way a rider with gloves can put the
        // centre of the map on a point to add it (see [MapCentre]).
        UP_CLICK("▲ click", "zoom +1 / paneo norte (✥) / foco arriba (UI) · el long de ▲ es una ráfaga de estos"),
        DOWN_CLICK("▼ click", "zoom -1 / paneo sur (✥) / foco abajo (UI)"),
        LEFT_CLICK("◀ click", "capas 🗺 / paneo oeste (✥) / foco a la izquierda"),
        RIGHT_CLICK("▶ click", "chips de paradas 📍 / paneo este (✥) / foco a la derecha"),
        CENTER_CLICK("● click", "centrarse y silenciar voz / añadir el centro del mapa (✥) / accionar el control focado"),
        CENTER_LONG("● long", "cambiar modo mapa ↔ UI"),
        POWER_LONG("long de ◀ o ▶", "guiar / parar la navegación"),
        ESCAPE("● doble", "pantalla atrás: un nivel de la pantalla en frente"),
    }

    /** The key codes measured on the unit. */
    private val keyOf = mapOf(
        KeyEvent.KEYCODE_VOLUME_UP to Key.UP,
        KeyEvent.KEYCODE_VOLUME_DOWN to Key.DOWN,
        KeyEvent.KEYCODE_MEDIA_PREVIOUS to Key.LEFT,
        KeyEvent.KEYCODE_MEDIA_NEXT to Key.RIGHT,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to Key.CENTER,
        KeyEvent.KEYCODE_POWER to Key.POWER,
        // Units that are remapped to a keyboard send DPAD and ENTER. Keeping them mapped
        // means a re-mapped QXS-001 works with no code change.
        KeyEvent.KEYCODE_DPAD_UP to Key.UP,
        KeyEvent.KEYCODE_DPAD_DOWN to Key.DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT to Key.LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT to Key.RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER to Key.CENTER,
        KeyEvent.KEYCODE_ENTER to Key.CENTER,
        KeyEvent.KEYCODE_SPACE to Key.CENTER,
    )

    /** The mode the rider is in. **UI by default** (see the class docs): the ring, with the
     *  zoom inside it as the `+` / `−` tiles. The UI side reads this flow, so the border of
     *  the ring is painted only in UI mode. The switch is announced with a toast **on the
     *  press** (see [switchMode]): when the toast was shown from the composition, the line of
     *  the default mode jumped at launch and at every screen change.
     */
    val mode = MutableStateFlow(Mode.UI)

    /**
     * The toast door, installed once by `KoveNavApplication`.
     *
     * The mode is announced **on the press of `● long`** (see [switchMode]), not from the UI:
     * the mode is one global state, and `RemoteUiScreen` composes on the main screen, on the
     * map screen and on the panel, so announcing it on composition showed the toast of the mode
     * the rider was **already in** (the default, at launch) and of the screen they had just
     * changed to, not the switch they made.
     *
     * Nullable and guarded as [handler]: a JVM unit test has no context, no main looper, and no
     * toast.
     */
    var toast: ((String) -> Unit)? = null

    /**
     * La puerta de `●` **en modo paneo**: **añadir el centro de la cámara como parada**
     * (see [MapCentre]). No hay tile propio para añadir: la pulsación es la del tile `✥` que el
     * rider está mirando, y un tile más en una columna que ya tenía ocho se midió como otro botón
     * más. No es una clave del anillo, así que no está en `RemoteUiKeys`.
     *
     * Installed by `KoveNavApplication`, for the same reason as [toast]: this object is a
     * singleton with no context, and `RouteOps.insertStopInRoute` needs the app context to save
     * the route. The press arrives on the binder thread of the media session, so the door runs
     * through [runOnMain].
     */
    var addCentre: (() -> Unit)? = null

    private val listeners = CopyOnWriteArraySet<(Action) -> Unit>()
    private val unmapped = mutableSetOf<Int>()

    /** The main-thread post of the long-click timer. Nullable and guarded as in [KoveLog]:
     *  a JVM unit test has no main looper, and the object must survive so the key code
     *  mapping can be tested there. */
    private val handler: Handler? = runCatching { Handler(Looper.getMainLooper()) }.getOrNull()

    private var pressed: Key? = null
    private var downAt = 0L
    private var longFired = false
    private var lastCode = -1
    /** When the last short press of `●` was released, and the single press waiting for the double
     *  window (see [centerDouble]). */
    private var centerUpAt = 0L
    private var pendingCenter: Runnable? = null

    /** The long-click timer, for the held keys (`●` and the power stream). */
    private val longRunnable = Runnable {
        val key = pressed
        if (key != null && !longFired) {
            longFired = true
            // A held `●` is the mode switch, not the first press of a doble: the single press
            // that is waiting for the double window goes out of the queue, so the rider who
            // presses `●` long does not also press a control 350 ms afterwards.
            pendingCenter?.let { handler?.removeCallbacks(it) }
            pendingCenter = null
            centerUpAt = 0L
            fire(longOf(key))
        }
    }

    fun addListener(block: (Action) -> Unit) = listeners.add(block)

    fun removeListener(block: (Action) -> Unit) = listeners.remove(block)

    /** A key code this unit is known to send, so a foreground window can take the press
     *  out of the app in front (see [MainActivity.dispatchKeyEvent]). */
    fun isMappedKey(event: KeyEvent): Boolean = keyOf.containsKey(event.keyCode)

    /**
     * The door of the focused window, shared by [MainActivity] and [MapPreviewActivity].
     * Returns true when the press is taken, so the key does not scroll or play whatever is
     * in front. The log line is written once per press (`repeatCount == 0`), so the rider
     * can read out of the shared log which window answered the remote: the map screen and
     * the main screen are two different activities, and only the one that has focus gets
     * the media keys.
     */
    fun windowKey(event: KeyEvent): Boolean {
        if (!isMappedKey(event)) return false
        val handled = onKey(event)
        if (handled && event.repeatCount == 0) {
            KoveLog.add(
                "mando",
                "ventana: código ${event.keyCode} " +
                    "(${KeyEvent.keyCodeToString(event.keyCode)}) acción=${event.action}",
            )
        }
        return handled
    }

    /**
     * ▲▼ as reported by the remote volume provider of [QxsMediaRemote]: androidx.media
     * 1.7.0 gives the direction (`VOLUME_RELATIVE_HIGHER` / `VOLUME_RELATIVE_LOWER`), not
     * the `KeyEvent`, so the DOWN/UP pair is synthesized. The long press of ▲ is a stream
     * of directions, which the [onDown]/[onUp] timers read as a stream of zoom clicks.
     */
    fun onVolumeDirection(direction: Int): Boolean {
        val keyCode = when (direction) {
            DIR_HIGHER -> KeyEvent.KEYCODE_VOLUME_UP
            DIR_LOWER -> KeyEvent.KEYCODE_VOLUME_DOWN
            else -> -1  // DIR_MUTE has no button on this unit
        }
        if (keyCode < 0) return false
        lastCode = keyCode
        onKey(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        onKey(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        return true
    }

    /** One key event of the remote. Returns true when consumed, so the keys do not change
     *  the volume, skip the music, or move the UI of the app in front. */
    fun onKey(event: KeyEvent): Boolean {
        lastCode = event.keyCode
        val key = keyOf[event.keyCode]
        if (key == null) {
            // Once per code, not once per repeat, so the rider can read the mapping table
            // out of the shared log.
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
        // The ▲/▼ long press arrives as a stream of short presses. Each pair is taken as a
        // click, which is what gives the fast zoom, so the timer is only armed on the first
        // press of a key and never restarted by a repeat.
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
        // `●` is the only key with a doble, so only its press waits for the double window. The
        // direction keys must answer at once: ▲▼ of a long press is a stream of zoom steps, and
        // delaying each by [DOUBLE_MS] would kill the fast zoom the rider feels.
        if (key == Key.CENTER) return centerDouble()
        fire(shortOf(key))
        return true
    }

    /**
     * `● doble` = the arrow atrás of the screen in front.
     *
     * The second short press of `●` released inside [DOUBLE_MS] is the escape, and the pending
     * single press is taken out of the queue: firing the single at once would make `●●` press the
     * ringed control and then close the card it has just opened, so the rider never went back
     * (a chip toggled, no level closed, and the log silent).
     *
     * With no main looper (a JVM unit test) there is no queue to delay, so the press fires at
     * once and the single-press tests keep their behaviour.
     */
    private fun centerDouble(): Boolean {
        val h = handler
        val now = SystemClock.elapsedRealtime()
        val prev = centerUpAt
        if (prev != 0L && now - prev <= DOUBLE_MS) {
            pendingCenter?.let { h?.removeCallbacks(it) }
            pendingCenter = null
            centerUpAt = 0L
            fire(Action.ESCAPE)
            return true
        }
        val r = Runnable {
            pendingCenter = null
            centerUpAt = 0L
            fire(Action.CENTER_CLICK)
        }
        pendingCenter = r
        centerUpAt = now
        return if (h != null) {
            h.postDelayed(r, DOUBLE_MS)
            true
        } else {
            fire(Action.CENTER_CLICK)
            true
        }
    }

    /** A post to the main thread, for the actions that write Compose state, show a `Toast`, or
     *  finish activities: the press can arrive on the binder thread of the media session / the
     *  volume provider (see [QxsMediaRemote]). Guarded as [handler]: no looper in a JVM test. */
    private fun runOnMain(block: () -> Unit) {
        val h = handler
        if (h == null) {
            runCatching { block() }
        } else {
            h.post { runCatching { block() } }
        }
    }

    private fun shortOf(key: Key) = when (key) {
        Key.UP -> Action.UP_CLICK
        Key.DOWN -> Action.DOWN_CLICK
        Key.LEFT -> Action.LEFT_CLICK
        Key.RIGHT -> Action.RIGHT_CLICK
        Key.CENTER -> Action.CENTER_CLICK
        // The unit has no short power press; if a re-mapped unit sends one, it is the same
        // navigation action as the held one.
        Key.POWER -> Action.POWER_LONG
    }

    private fun longOf(key: Key) = when (key) {
        Key.UP, Key.DOWN -> shortOf(key)  // auto-repeat: the stream of short presses wins
        Key.LEFT, Key.RIGHT, Key.POWER -> Action.POWER_LONG
        Key.CENTER -> Action.CENTER_LONG
    }

    private fun fire(action: Action) {
        KoveLog.add("mando", "QXS-001 código $lastCode ${action.label} → ${action.desc}")
        listeners.forEach { l ->
            runCatching { l(action) }.onFailure { e ->
                KoveLog.add("mando", "${action.label} falló: ${e.message}")
            }
        }
        runCatching { apply(action) }.onFailure { e ->
            KoveLog.add("mando", "${action.label} no se aplicó: ${e.message}")
        }
        // Last, because the delegated keys write `KoveState.handlebarKey` inside
        // [HandlebarKeyManager.dispatch] and the phone UI should show the remote name (▲,
        // ●) of the press, not the internal key name.
        KoveState.handlebarKey.value = "mando ${action.label} → ${action.desc}"
    }

    /** Applies an action. Zoom and centre go through [HandlebarKeyManager], so the phone
     *  that owns the camera and the panel that owns it when the phone sleeps keep one
     *  single rule, and the ENTER listener of the guidance mute is reused. */
    private fun apply(action: Action) {
        val ui = mode.value == Mode.UI
        // `✥` pan mode (see [KoveState.panMode]): in modo mapa, the four direction keys move the
        // camera a quarter of the visible screen, and `●` drops the centre as a stop. Without it,
        // ▲▼ are the zoom, ◀▶ the two panels and `●` the recenter, as always.
        val pan = !ui && KoveState.panMode.value
        when (action) {
            Action.POWER_LONG -> toggleNavigation()
            Action.CENTER_LONG -> switchMode()
            Action.UP_CLICK -> when {
                ui -> RemoteUiFocus.moveUp()
                pan -> HandlebarKeyManager.dispatchPan(1, 0)
                else -> HandlebarKeyManager.dispatch(HandlebarKey.UP)
            }
            Action.DOWN_CLICK -> when {
                ui -> RemoteUiFocus.moveDown()
                pan -> HandlebarKeyManager.dispatchPan(-1, 0)
                else -> HandlebarKeyManager.dispatch(HandlebarKey.DOWN)
            }
            Action.LEFT_CLICK -> when {
                ui -> RemoteUiFocus.moveLeft()
                pan -> HandlebarKeyManager.dispatchPan(0, -1)
                else -> toggle(KoveState.layersOpen, "panel de capas")
            }
            Action.RIGHT_CLICK -> when {
                ui -> RemoteUiFocus.moveRight()
                pan -> HandlebarKeyManager.dispatchPan(0, 1)
                else -> toggle(KoveState.poisOpen, "chips de paradas")
            }
            Action.CENTER_CLICK -> when {
                ui -> RemoteUiFocus.activate()
                // In pan mode the centre key is the door of adding: the point the camera is on goes
                // into the route. It writes Compose state and saves the route, so it runs on the
                // main thread.
                pan -> runOnMain { addCentre?.invoke() }
                else -> HandlebarKeyManager.dispatch(HandlebarKey.ENTER)
            }
            // `● doble` is the arrow atrás of the screen in front, and the door belongs to the
            // screen (see [RemoteUiFocus.escape]): the menu knows its sub-screens, the map knows
            // the shared panels, the panel knows its own. The door writes Compose state and
            // finishes activities, so it runs on the main thread.
            Action.ESCAPE -> runOnMain { RemoteUiFocus.escape() }
        }
    }

    /** What the rider reads on the phone at the press of `● long` (see [switchMode]). The line
     *  says the mode the rider has **entered**, and in modo mapa it says whether `✥` pan mode is
     *  on, because in that mode ▲▼◀▶ move the camera and `●` adds the centre. */
    private fun modeToast() = if (mode.value == Mode.UI)
        "Modo UI: ▲▼◀▶ mueven el anillo · ● acciona"
    else if (KoveState.panMode.value)
        "Modo mapa con paneo ✥: ▲▼◀▶ mueven la cámara · ● añade el centro"
    else
        "Modo mapa: ▲▼ zoom · ◀▶ capas / paradas · ● centrar y voz"

    private fun announce(text: String) {
        val show = toast ?: return
        // A Toast needs a looper, and the press can arrive on the binder thread of the volume
        // provider, so the toast goes through the same main-thread post as the escape.
        runOnMain { show(text) }
    }

    private fun switchMode() {
        mode.value = if (mode.value == Mode.UI) Mode.MAP else Mode.UI
        KoveLog.add(
            "mando",
            "modo ${if (mode.value == Mode.UI) "UI (foco en los controles)" else "MAPA (cámara)"}",
        )
        // The toast belongs to the press: [switchMode] is the only door that changes the mode, so
        // the line read is the switch made with `● long`, not the default mode at launch, and not
        // the mode of the screen the rider has just changed to.
        announce(modeToast())
        // Entering UI mode draws the ring on the first control of the screen, so the rider
        // sees a control ringed at once and `●` has something to press.
        if (mode.value == Mode.UI) RemoteUiFocus.ringTheFirst()
    }

    /** `●` long in map mode: guide with the stops of the route card, stop when it runs.
     *  `KEY_POWER` (a direction key held) does the same, in both modes. `Seguir ruta` on the
     *  ring (the phone card or the panel card) is the same press: one rule and one door on
     *  [RouteOps.guide]. */
    private fun toggleNavigation() {
        if (KoveState.navRunning.value) {
            KoveRuntime.nav?.stopNavigation()
            KoveLog.add("mando", "navegación parada")
            return
        }
        RouteOps.guide()
    }

    private fun toggle(state: MutableStateFlow<Boolean>, name: String) {
        val on = !state.value
        state.value = on
        KoveLog.add("mando", "$name ${if (on) "abierta" else "cerrada"}")
    }
}
