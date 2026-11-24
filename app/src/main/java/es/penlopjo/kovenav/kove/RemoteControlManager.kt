package es.penlopjo.kovenav.kove

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.ModeBurst
import es.penlopjo.kovenav.core.ModeBurstRules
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
 * ## Three modes
 *
 * `● long` **cycles** the three of them, in this order: [Mode.UI] → [Mode.MAP_ZOOM] →
 * [Mode.MAP_PAN] → [Mode.UI]. [Mode.UI] is the ring of controls in [RemoteUiFocus] (▲▼◀▶ move
 * the ring, `●` runs the ringed control); [Mode.MAP_ZOOM] is the camera zoomed (▲▼ are the zoom,
 * `●` the recenter and the voice mute, and ◀▶ **hace nada**: the layers and the chips of paradas
 * have their own tile in the column of the two screens, so the remote does not duplicate them);
 * [Mode.MAP_PAN] is the same camera walked a quarter of the visible screen per direction key
 * (the step lives in [MapCentre]); `●` does not drop anything there (adding a point is no longer
 * a key of the remote). With gloves the map door **is** the
 * cycle: there is no `✥` tile, the way into modo mapa(paneo) is `● long`. `KEY_POWER` (a direction
 * key held) guides or stops navigation in every mode, which is
 * the useful answer to a key no app can swallow.
 *
 * **The two map modes exist only on the screens that show a map** (the phone's mapa and the
 * panel with the phone asleep, see [mapScreenInFront]): on the menu of [MainActivity] or with
 * no screen in front the remote is always the ring, and `● long` **does not change the mode**
 * — the press answers in the log and in the toast, because a silent press is the dead remote
 * the rider reads. The mode itself is kept, never rewritten: a rider who pans, closes the map
 * and opens it again gets the same paneo.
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
 * mode is one Flow and it survives the process kill: `KoveNavApplication` reads
 * `MainActivity.KEY_MODE` at launch and calls [startMode], and the door [modePersist] writes it
 * back at the press, so a rider who left the camera in modo mapa(paneo) mid-ride gets paneo
 * back, not the ring. The switch is announced with a toast on the phone, **on the press** (see
 * [switchMode]), not on composition.
 */
object RemoteControlManager {

    /** A press held at least this long is a long click. The unit holds its long keys ~2 s,
     *  and its auto-repeat stream is 155 ms per press, so 550 ms is safely between both. */
    const val LONG_MS = 550L

    /** The window of `● doble`: two short presses of `●` released inside this time are the
     *  escape, not two presses of the ring (see [centerDouble]).
     *
     *  The single press of `●` is **delayed** by this time, so a doble does not press the
     *  ringed control and then close the card it has just opened. The rider's double with gloves
     *  measured **over** 350 ms in the field and did not escape, so the window opened to 480 ms:
     *  still below [LONG_MS] (a hold keeps being `● long`) and above the ~155 ms the firmware
     *  keeps eating. The gap of every second `●` is now logged (see [centerDouble]): a double
     *  that never logs the gap had its second pulse eaten by the firmware, not a slow gloves.
     */
    const val DOUBLE_MS = 480L

    /** The volume directions `android.media.VolumeProvider.onAdjustVolume` sends. The
     *  framework has no named constants for them (only `-1` lower, `1` higher, `0` mute), so
     *  the names live here, next to the mapping that uses them. */
    const val DIR_LOWER = -1
    const val DIR_HIGHER = 1
    const val DIR_MUTE = 0

    /** The three answers of the remote (see the class docs). **One** Flow of three values, not
     *  one Flow per mode: the two screens and the panel read one answer, and `● long` cycles the
     *  three of them, so a rider cannot land in a combination of zoom + paneo no key asks for. */
    enum class Mode { UI, MAP_ZOOM, MAP_PAN }

    /** Which physical key a key code is. */
    enum class Key { UP, DOWN, LEFT, RIGHT, CENTER, POWER }

    /** The actions of the remote. Only 8 channels exist on this unit: 4 short keys, the
     *  held `●`, the held direction key (= power), the `●` doble, and the auto-repeat streams. */
    enum class Action(val label: String, val desc: String) {
        // ▲▼◀▶ mean three things, and the log line has to say all of them: in modo mapa(zoom)
        // ▲▼ are the zoom and ◀▶ hace nada; in modo mapa(paneo) (see [MapCentre]) the four
        // of them move the camera a quarter of the screen, which is the only way a rider with
        // gloves can put the centre of the map on a point to add it; in modo UI they move the
        // ring (the rider reads this log in the field, and needs to know which mode answered).
        UP_CLICK("▲ click", "zoom +1 (mapa zoom) / paneo norte (mapa paneo) / foco arriba (UI) · el long de ▲ es una ráfaga de estos"),
        DOWN_CLICK("▼ click", "zoom -1 (mapa zoom) / paneo sur (mapa paneo) / foco abajo (UI)"),
        LEFT_CLICK("◀ click", "nada en modo mapa(zoom) / paneo oeste (mapa paneo) / foco a la izquierda"),
        RIGHT_CLICK("▶ click", "nada en modo mapa(zoom) / paneo este (mapa paneo) / foco a la derecha"),
        CENTER_CLICK("● click", "centrarse and mute voice (mapa zoom) / control accionated (UI) · ● no-op in map mode (mapa paneo)"),
        CENTER_LONG("● long", "cambiar modo UI → mapa(zoom) → mapa(paneo) → UI"),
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
     *  the ring is painted only in UI mode, and the two screens and the panel read the same
     *  value. The switch is announced with
     *  a toast **on the press** (see [switchMode]): when the toast was shown
     *  from the composition, the line of the default mode jumped at launch and at every screen
     *  change. At launch the mode is the one the prefs hold, restored by [startMode].
     */
    val mode = MutableStateFlow(Mode.UI)

    /**
     * The announcement of the press, as a **burst** the painted Kove panel superimposes over the band
     * (see [ModeBurstRules]): words with a life, not a band slot. The rider's reading of 2026-11-24 is
     * the rule: *what I see on the TFT is a fixed panel, not a toast; the announcement has to sit over
     * the rest of the elements and last a small time*. The phone answers the same press with the Toast of
     * [modeToast], so the words are one door (rule 3), and the rider with the phone in the pocket reads
     * the switch on the bike screen.
     */
    val modeBurst = MutableStateFlow<ModeBurst?>(null)

    /**
     * The prefs door of the mode, installed once by `KoveNavApplication` (it writes
     *  `MainActivity.KEY_MODE` with the enum name): the manager is a singleton with no context,
     *  so it cannot open prefs on its own. Called by the press that changes the mode
     *  ([switchMode]), never from the UI.
     *
     *  The value written is the **enum name**, so the pref is readable in a `SharedPreferences`
     *  dump, and a mode that stops existing in the enum falls back to [Mode.UI] at the next
     *  launch (see `KoveNavApplication`).
     *
     *  Nullable and guarded as [toast]: a JVM unit test has no prefs to write.
     */
    var modePersist: ((Mode) -> Unit)? = null

    /** The mode restored at launch: `KoveNavApplication` reads `MainActivity.KEY_MODE` from
     *  prefs and calls this before the screens compose, because the manager has no context
     *  to read them. It does not draw a ring and it does not toast: at launch no control is
     *  registered yet, and the toast belongs to the press (see [toast]); the line of the mode
     *  read is logged by the app that reads the pref. */
    fun startMode(m: Mode) {
        mode.value = m
    }

    /** The screens that show a map: `map` (the overlay of [MapPreviewActivity], the mapa
     *  of the phone) and [RemoteUiFocus.OWNER_TFT] (the panel, the same map camera seen from
     *  the bike: with the phone asleep the panel *is* a map, and the map modes are the only
     *  way a rider with gloves can walk that camera). The menu of [MainActivity] and the root
     *  with no screen in front show no map, and the map modes [Mode.MAP_ZOOM] and
     *  [Mode.MAP_PAN] do not exist there (see [switchMode] and [ringLive]). */
    private fun mapScreenInFront(): Boolean = mapScreenOf(RemoteUiFocus.activeOwner.value)

    /** The rule of [mapScreenInFront] as arguments: [RemoteUiCompose] and the panel watch
     *  their Flows and answer through it, and the JVM tests check the gate of [switchMode]
     *  screen by screen (same rule as [ringLive]). */
    fun mapScreenOf(ownerInFront: String): Boolean =
        ownerInFront == "map" || ownerInFront == RemoteUiFocus.OWNER_TFT

    /** The mode the screen in front answers with: the map modes only live where there is a
     *  map (see [mapScreenInFront]); on the other screens the rider is in the ring whatever
     *  the mode says, and the mode itself stays as it is — the rider who pans, closes the
     *  map and opens it again gets the same paneo, and a silent rewrite would lose it. */
    private fun modeInFront(): Mode = if (mapScreenInFront()) mode.value else Mode.UI

    /** Whether the ring is live on a screen: modo UI, or a screen where the map modes do
     *  not exist (the same rule as [mapScreenInFront], as arguments so [RemoteUiCompose]
     *  and the panel can watch their Flows and repaint the border: a ringed tile of a map
     *  screen in modo mapa has no border, because there the ring is dead). */
    fun ringLive(mode: Mode, ownerInFront: String): Boolean =
        mode == Mode.UI || !mapScreenOf(ownerInFront)

    /** The cycle of `● long` (see [switchMode]), as a function so the JVM tests can read
     *  the mapping and the door can refuse it off the map screens. */
    fun nextMode(m: Mode): Mode = when (m) {
        Mode.UI -> Mode.MAP_ZOOM
        Mode.MAP_ZOOM -> Mode.MAP_PAN
        Mode.MAP_PAN -> Mode.UI
    }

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
            KoveState.qxsKeys.value =
                "última tecla ${KeyEvent.keyCodeToString(event.keyCode)} por la ventana (el móvil estaba encendido)"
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
        if (prev != 0L) {
            // The measurement the field needs: did the second `●` arrive, and how far from the
            // first one? A double that never logs this line had its second pulse eaten by the
            // firmware (its stream is ~155 ms per press), not a timing problem.
            KoveLog.add("mando", "● second: ${now - prev} ms from the previous one (window: ${DOUBLE_MS} ms)")
        }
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
        when (action) {
            Action.POWER_LONG -> toggleNavigation()
            Action.CENTER_LONG -> switchMode()
            // ▲▼ are the zoom in modo mapa(zoom), they move the ring in modo UI, and in modo
            // mapa(paneo) (see [MapCentre]) the four direction keys
            // walk the camera a quarter of the visible screen, which is how a rider with gloves
            // aims the centre of the map without touching the phone.
            Action.UP_CLICK -> when (modeInFront()) {
                Mode.UI -> RemoteUiFocus.moveUp()
                Mode.MAP_PAN -> HandlebarKeyManager.dispatchPan(1, 0)
                Mode.MAP_ZOOM -> HandlebarKeyManager.dispatch(HandlebarKey.UP)
            }
            Action.DOWN_CLICK -> when (modeInFront()) {
                Mode.UI -> RemoteUiFocus.moveDown()
                Mode.MAP_PAN -> HandlebarKeyManager.dispatchPan(-1, 0)
                Mode.MAP_ZOOM -> HandlebarKeyManager.dispatch(HandlebarKey.DOWN)
            }
            Action.LEFT_CLICK -> when (modeInFront()) {
                Mode.UI -> RemoteUiFocus.moveLeft()
                Mode.MAP_PAN -> HandlebarKeyManager.dispatchPan(0, -1)
                // The panel of capas and the chips de paradas have their own tile in the column of
                // the two screens, so ◀▶ do not duplicate them in modo mapa(zoom): the press
                // answers **in the log**, because a silent key is the dead remote the rider reads.
                Mode.MAP_ZOOM -> KoveLog.add("mando", "◀ no hace nada en modo mapa(zoom)")
            }
            Action.RIGHT_CLICK -> when (modeInFront()) {
                Mode.UI -> RemoteUiFocus.moveRight()
                Mode.MAP_PAN -> HandlebarKeyManager.dispatchPan(0, 1)
                Mode.MAP_ZOOM -> KoveLog.add("mando", "▶ no hace nada en modo mapa(zoom)")
            }
            Action.CENTER_CLICK -> when (modeInFront()) {
                Mode.UI -> RemoteUiFocus.activate()
                // `●` no longer drops the centre as a stop: adding a point is no longer a door of
                // the remote (the finger's long press on the map, the `＋` of the rows and the
                // chips of paradas keep it). The press answers in the log, because a silent key
                // is the dead remote the rider reads (same rule as ◀▶ in modo mapa(zoom)).
                Mode.MAP_PAN -> KoveLog.add("mando", "● no hace nada en modo mapa(paneo)")
                Mode.MAP_ZOOM -> HandlebarKeyManager.dispatch(HandlebarKey.ENTER)
            }
            // `● doble` is the arrow atrás of the screen in front, and the door belongs to the
            // screen (see [RemoteUiFocus.escape]): the menu knows its sub-screens, the map knows
            // the shared panels, the panel knows its own. The door writes Compose state and
            // finishes activities, so it runs on the main thread.
            Action.ESCAPE -> runOnMain { RemoteUiFocus.escape() }
        }
    }

    /** What the rider reads on the phone when a press changes the mode (see [switchMode]).
     *  The line names the mode the rider has **entered**, and what ▲▼◀▶ and
     *  `●` do in it: the rider reads the toast in the field, with gloves on. */
    internal fun modeToast() = when (mode.value) {
        Mode.UI -> "Modo UI: ▲▼◀▶ mueven el anillo · ● acciona"
        Mode.MAP_PAN -> "Modo mapa(paneo): ▲▼◀▶ mueven la cámara · ● nada"
        Mode.MAP_ZOOM -> "Modo mapa(zoom): ▲▼ zoom · ◀▶ nada · ● centrar y voz"
    }

    /** The words the log prints for a mode: `mapa(zoom)` / `mapa(paneo)` are the words the
     *  tiles, the KDocs and the toast use, so the log of the field and the screen say the
     *  same thing. */
    private fun modeLabel(m: Mode) = when (m) {
        Mode.UI -> "UI (foco en los controles)"
        Mode.MAP_PAN -> "mapa(paneo)"
        Mode.MAP_ZOOM -> "mapa(zoom)"
    }

    /**
     * The words the **painted Kove card** prints for the mode: the same door as [modeToast], cut for
     * the card width the panel pays (`KoveSize.GUIDE_CARD_W`, 230 dp), in the two rows the type scale
     * gives (`KoveSp.TITLE` the name, `KoveSp.BODY` the keys).
     *
     * The field reports that fixed it: 2026-11-23 *los avisos de cambio de modo del mando no se
     * muestran en la TFT* (the line lived **after** the `ringLive` gate, which is false for the two map
     * modes), and 2026-11-24 with the frames flowing *no se ven los toast de cambio de modo del mando
     * remoto en la TFT*. A Toast is a phone surface: in the pocket there is no phone. The line the panel
     * painted was drawn on the ring canvas at the edge of the top strip (`y = topStrip + tile`), at
     * `KoveSp.META` — 12 sp × 2,0 × 0,7 = **16,8 px = 1,68 mm** at the head-unit pitch, 12 px tall, over
     * the tile column (`x 18..450`), 4 px under the strip. Measured on `tmp/field/2026-11-24-toast-tft`.
     * The rider read nothing. The words here are the same words, in a card the band pays, at the floor
     * the table defines, and the two rows are the shortest the rider can read at speed.
     */
    internal fun modeCardLines(): Pair<String, String> = when (mode.value) {
        Mode.UI -> "Modo UI" to "▲▼◀▶ anillo · ● acciona"
        Mode.MAP_ZOOM -> "Modo mapa(zoom)" to "▲▼ zoom · ● centrar+voz"
        Mode.MAP_PAN -> "Modo mapa(paneo)" to "▲▼◀▶ cámara · ● nada"
    }

    /** The prefs write of the mode, guarded as the door itself: a JVM unit test has no prefs,
     *  and the mode keeps working in memory (see [modePersist]). */    private fun persistMode() {
        modePersist?.invoke(mode.value)
    }

    private fun announce(text: String) {
        val show = toast ?: return
        // A Toast needs a looper, and the press can arrive on the binder thread of the volume
        // provider, so the toast goes through the same main-thread post as the escape.
        runOnMain { show(text) }
    }

    /** The words of the press, cut for the painted card, with the life the rule gives. **One burst at a
     *  time**: the press replaces the words of the previous one, so the panel paints one announcement and
     *  the newer press is never queued behind an older one. */
    private fun postBurst() {
        val (t, k) = modeCardLines()
        modeBurst.value = ModeBurstRules.burst(t, k, System.currentTimeMillis())
    }

    /** The expiry, guarded. The panel posts this at the end of the life; a burst that has not expired
     *  stays, so a late post of an older press cannot kill the words of the newer one (the same guard
     *  rule the log doors use). */
    fun expireBurst(nowMs: Long) {
        val b = modeBurst.value ?: return
        if (ModeBurstRules.visible(b, nowMs)) return
        modeBurst.value = null
        KoveLog.add(
            "pintado",
            "el aviso del modo se borra: \"${b.title}\" vivió ${b.lifeMs} ms · la banda queda libre",
        )
    }

    /** `●` long: the cycle UI → modo mapa(zoom) → modo mapa(paneo) → UI. The three modes are
     *  a **cycle**, not a toggle: a rider panning has to be able to go back to the zoom of the
     *  camera without leaving modo mapa and re-entering it, and a toggle of two states cannot
     *  say which of the two map answers the rider is in.
     *
     *  The cycle **runs only on a screen that shows a map** (see [mapScreenInFront]): the
     *  mapa of the phone and the panel with the phone asleep. On the menu or with no screen
     *  in front the press changes nothing — not even the mode the rider will get back when
     *  the map opens again — and it answers in the log and the toast, because a silent
     *  press is the dead remote the rider reads. */
    private fun switchMode() {
        if (!mapScreenInFront()) {
            KoveLog.add(
                "mando",
                "● long outside the map screens: el mode stays ${modeLabel(mode.value)} (screen in front: '${RemoteUiFocus.activeOwner.value}')",
            )
            announce("Modos mapa(zoom)/mapa(paneo) only on the screen that shows a map: el modo no cambia here")
            return
        }
        mode.value = nextMode(mode.value)
        persistMode()
        KoveLog.add("mando", "modo ${modeLabel(mode.value)}")
        // The toast belongs to the press: [switchMode] is the only door that changes
        // the mode, so the line read is the switch made at the press, not the default
        // mode at launch, and not the mode of the screen the rider has just changed to.
        announce(modeToast())
        // The painted panel answers the same press with the same words, as a burst that lives a small
        // time and is drawn **over** the band (no card pays a slot). The press is the only door that
        // changes the mode, so the burst belongs to the press, as the toast does.
        postBurst()
        // Entering UI mode draws the ring on the first control of the screen, so the rider
        // sees a control ringed at once and `●` has something to press.
        if (mode.value == Mode.UI) RemoteUiFocus.ringTheFirst()
    }

    /** `●` long in map mode: guide with the stops of the route card, stop when it runs.
     *  `KEY_POWER` (a direction key held) does the same, in the three modes. `Seguir` on the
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
}
