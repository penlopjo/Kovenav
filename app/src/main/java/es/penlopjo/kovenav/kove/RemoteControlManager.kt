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
import es.penlopjo.kovenav.core.RemoteCursor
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

    /** Set while an Android Auto session paints: the remote steers the projected UI instead
     *  of zoom/pan/UI/volume. The lambda takes the mapped key and whether the press is going
     *  down, and returns true when it consumed the press (the normal action stands down). The
     *  Android Auto link sets it on [start] and clears it on [stop], the same listener pattern
     *  the handlebar keys use; a press outside a session keeps its normal action. */
    @Volatile
    var androidAutoKeyInterceptor: ((Key, Boolean) -> Boolean)? = null

    /** Cue del OSD de volumen: cuando ▲▼ atiende el volumen del sistema (no el anillo ni el
     *  mapa), [QxsMediaRemote] apunta aquí cuándo y hacia dónde; las superficies que pintan el
     *  frame (la preview de banco y, más adelante, el pintado de la TFT) muestran su marcador
     *  unos segundos: en la moto el rider mira la TFT, y la barra del teléfono no se ve allí. */
    @Volatile var volumeCueAt = 0L
    @Volatile var volumeCueDir = 0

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
    internal fun mapScreenInFront(): Boolean = mapScreenOf(RemoteUiFocus.activeOwner.value)

    /** The rule of [mapScreenInFront] as arguments: [RemoteUiCompose] and the panel watch
     *  their Flows and answer through it, and the JVM tests check the gate of [switchMode]
     *  screen by screen (same rule as [ringLive]). */
    fun mapScreenOf(ownerInFront: String): Boolean =
        ownerInFront == "map" || ownerInFront == RemoteUiFocus.OWNER_TFT

    /** The mode the screen in front answers with: the map modes only live where there is a
     *  map (see [mapScreenInFront]); on the other screens the rider is in the ring whatever
     *  the mode says, and the mode itself stays as it is — the rider who pans, closes the
     *  map and opens it again gets the same paneo, and a silent rewrite would lose it. */
    internal fun modeInFront(): Mode = if (mapScreenInFront()) mode.value else Mode.UI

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

    internal val listeners = CopyOnWriteArraySet<(Action) -> Unit>()
    private val unmapped = mutableSetOf<Int>()

    /** The main-thread post of the long-click timer. Nullable and guarded as in [KoveLog]:
     *  a JVM unit test has no main looper, and the object must survive so the key code
     *  mapping can be tested there. */
    private val handler: Handler? = runCatching { Handler(Looper.getMainLooper()) }.getOrNull()

    private var pressed: Key? = null
    private var downAt = 0L
    private var longFired = false
    internal var lastCode = -1
    /** When the last short press of `●` was released, and the single press waiting for the double
     *  window (see [centerDouble]). */
    private var centerUpAt = 0L
    private var pendingCenter: Runnable? = null

    /** El ▶ guarda la subida para su doble (puerta del modo cursor AA, banco 2026-12-07). */
    private var rightUpAt = 0L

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
            // Dentro del modo cursor, el ▶ retenido es el toque al cursor: el ▶ corto mueve un
            // paso a la derecha y la retención es el «toca» (el ● lo roba la sesión de radio de
            // gearhead, banco 17:18: el 85 no llega a ninguna parte). Fuera del modo cursor el
            // ▶ retenido sigue siendo POWER como siempre.
            if (RemoteCursor.active && key == Key.RIGHT) fire(Action.CENTER_CLICK)
            else fire(longOf(key))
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
        // ▲▼ tienen dos vidas: el anillo (modo UI con objetivos en la pantalla) y el mapa
        // (zoom/paneo delante). Cuando ninguna las atiende -- el menú, la preview de AA, el
        // móvil en el bolsillo -- la tecla pertenece al volumen del sistema. Banco 2026-12-07:
        // «el volumen realmente no sube» -- capturadas para una acción que no tenía nada que
        // hacer, el provider se las comía y el volumen del sistema nunca se movía.
        val answered = !RemoteCursor.available && (
            modeInFront() != Mode.UI || RemoteUiFocus.activeTargets().isNotEmpty()
        )
        onKey(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        onKey(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        return answered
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
        if (volumePassesToSystem(key, RemoteCursor.available)) return false
        // While Android Auto paints, the same remote steers the projected UI: the press goes
        // to the session and the zoom/pan/UI/volume action stands down, the rider having no
        // other control on the road. The interceptor is set only while the session is live.
        val interceptor = androidAutoKeyInterceptor
        if (interceptor != null && interceptor(key, event.action == KeyEvent.ACTION_DOWN)) {
            return true
        }
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> onDown(key)
            KeyEvent.ACTION_UP -> onUp(key)
            else -> false
        }
    }

    internal fun volumePassesToSystem(key: Key, autoFrameAvailable: Boolean): Boolean =
        autoFrameAvailable && (key == Key.UP || key == Key.DOWN)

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
        // `●` waits for the double window and ▶ carries a doble that does NOT wait (the first
        // press fires at once, [rightDouble] only reads the gap). The direction keys must answer
        // at once: ▲▼ of a long press is a stream of zoom steps, and delaying each by
        // [DOUBLE_MS] would kill the fast zoom the rider feels.
        if (key == Key.CENTER) return centerDouble()
        // El ● doble quedó robado: con gearhead conectado su sesión de radio (tunein.player,
        // active en dumpsys media_session) se traga el KEYCODE_PLAYPAUSE y la ventana nunca lo
        // ve (banco 17:18: ▲▼◀▶ llegan por la ventana, el 85 no llega a ninguna parte). El ▶ sí
        // llega, así que el doble de ▶ es la puerta del modo cursor mientras hay frame.
        if (key == Key.RIGHT && rightDouble()) return true
        fire(shortOf(key))
        return true
    }

    /**
     * El segundo ▶ corto soltado dentro de [DOUBLE_MS] con frame proyectado entra y sale del
     * modo cursor (la puerta [Action.ESCAPE] ya lo hace cuando [RemoteCursor] está disponible).
     * El primer ▶ sigue respondiendo al instante (mover el cursor un paso o el foco a la
     * derecha): delaying it would break the fast walk of the ring, y un paso de cursor de más
     * al entrar al modo es lo que cuesta un doble sin ventana de espera.
     */
    private fun rightDouble(): Boolean {
        val now = SystemClock.elapsedRealtime()
        val prev = rightUpAt
        rightUpAt = now
        if (prev != 0L && now - prev <= DOUBLE_MS && RemoteCursor.available) {
            KoveLog.add(
                "mando",
                "▶ second: ${now - prev} ms from the previous one (window: ${DOUBLE_MS} ms) · doble = modo cursor",
            )
            fire(Action.ESCAPE)
            return true
        }
        return false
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
    internal fun runOnMain(block: () -> Unit) {
        val h = handler
        if (h == null) {
            runCatching { block() }
        } else {
            h.post { runCatching { block() } }
        }
    }


    /** `●` long in map mode: guide with the stops of the route card, stop when it runs.
     *  `KEY_POWER` (a direction key held) does the same, in the three modes. `Seguir` on the
     *  ring (the phone card or the panel card) is the same press: one rule and one door on
     *  [RouteOps.guide]. */
    internal fun toggleNavigation() {
        if (KoveState.navRunning.value) {
            KoveRuntime.nav?.stopNavigation()
            KoveLog.add("mando", "navegación parada")
            return
        }
        RouteOps.guide()
    }
}
