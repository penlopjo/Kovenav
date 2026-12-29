package es.penlopjo.kovenav.kove

import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.PdfStripStore
import es.penlopjo.kovenav.core.RoadbookStrip
import es.penlopjo.kovenav.core.RoadbookStore
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArraySet

/**
 * The handlebar remote of the Kove 800X. The TFT sends key presses over BLE as
 * `{"msg_id":27,"func":"MUSIC","act":"control","status":N}` (the same payload comes
 * with `func` KEY/MEDIA and `act` key), where status is 0 ESC, 1 ENTER, 2 UP, 3 DOWN.
 *
 * The phone UI lives on the phone, which the rider does not touch while riding, so
 * these keys are the only controls on the road. They act on the map that **owns** the
 * camera ([CameraMirror]): the phone map while its screen is awake (the mirror pushes the
 * camera to the TFT, so the rider sees the zoom on the bike screen), and the TFT panel
 * when the phone sleeps. UP/DOWN zoom, ENTER re-centres, ESC frames the whole route.
 */
enum class HandlebarKey { ESC, ENTER, UP, DOWN }

/** Cuántos puntos de página desplaza un UP/DOWN de la tira en PDF: un cuarto de la ventana de
 *  1024 pt del lienzo, para que un pulgar largo recorra la hoja sin saltarla entera. */
private const val SHEET_PDF_STEP_PT = 256f

/** Mueve la hoja que manda (la tira en PDF si hay, si no la OpenRally), con su línea de log:
 *  una tecla del manillar que no escribe nada es un mando muerto que el rider no puede leer. */
private fun shiftSheet(dir: Int) {
    if (PdfStripStore.strip.value != null) {
        PdfStripStore.shift(dir * SHEET_PDF_STEP_PT)
        KoveLog.add("manillar", "tecla del manillar: la tira en PDF se desplaza ${dir * SHEET_PDF_STEP_PT.toInt()} pt")
    } else {
        RoadbookStore.shiftManual(dir)
        KoveLog.add("manillar", "tecla del manillar: la hoja del roadbook ${if (dir > 0) "avanza" else "retrocede"} ${kotlin.math.abs(dir)} fila(s)")
    }
}

object HandlebarKeyManager {

    private val listeners = CopyOnWriteArraySet<(HandlebarKey) -> Unit>()

    fun addListener(block: (HandlebarKey) -> Unit) {
        listeners.add(block)
    }

    fun removeListener(block: (HandlebarKey) -> Unit) {
        listeners.remove(block)
    }

    /** Parses one BLE/TCP payload and dispatches the key it contains. */
    fun processJson(text: String): Boolean {
        if (text.isBlank()) return false
        var handled = false
        Regex("""\{[^{}]*\}""").findAll(text).forEach { match ->
            val json = try { JSONObject(match.value) } catch (_: Exception) { return@forEach }
            val func = json.optString("func")
            val act = json.optString("act")
            val isKey = func.equals("MUSIC", ignoreCase = true) ||
                func.equals("KEY", ignoreCase = true) ||
                func.equals("MEDIA", ignoreCase = true)
            val isControl = act.equals("control", ignoreCase = true) ||
                act.equals("key", ignoreCase = true) ||
                act.isEmpty()
            if (!isKey || !isControl) return@forEach
            val status = json.optInt("status", json.optInt("key", json.optInt("button", -1)))
            val key = when (status) {
                0 -> HandlebarKey.ESC
                1 -> HandlebarKey.ENTER
                2 -> HandlebarKey.UP
                3 -> HandlebarKey.DOWN
                else -> null
            }
            if (key != null) {
                dispatch(key)
                handled = true
            }
        }
        return handled
    }

    /**
     * **modo mapa(paneo)** (`RemoteControlManager.Mode.MAP_PAN`, entered by `● long`, see [MapCentre]
     * and [RemoteControlManager.mode]): the direction keys of the remote walk the centre of the map
     * of the screen that owns the camera. The step of a press is **just the centre of the live
     * camera plus a value that depends on the zoom it has** at the moment of the press (`cameraPosition`
     * on that screen, never a published snapshot: a mirror snapshot can carry the zoom of a screen
     * that slept, and a step built from a zoom 4,8 would jump hundreds of km, the map going *miles
     * de km* per key). ▲ north, ▼ south, ▶ east, ◀ west; the mirror carries the framing to the
     * other screen as it carries a zoom.
     *
     * A pan press with no live camera answers **in the log**, because a silent press is the
     * dead remote the rider reads (the same rule the escape door follows at the root).
     */
    fun dispatchPan(dRow: Int, dCol: Int) {
        val phoneOwns = CameraMirror.phoneOwns()
        val word = when {
            dRow > 0 -> "norte"
            dRow < 0 -> "sur"
            dCol > 0 -> "este"
            else -> "oeste"
        }
        KoveState.handlebarKey.value = "paneo $word"
        KoveLog.add(
            "manillar",
            "paneo $word (the step of the live camera of ${if (phoneOwns) "el móvil" else "la TFT"})",
        )
        if (phoneOwns) CameraMirror.phonePanBy(dRow, dCol) else {
            val panel = KoveRuntime.panel ?: run {
                KoveLog.add("manillar", "paneo $word sin panel: no camera to walk")
                return
            }
            panel.panBy(dRow, dCol)
        }
    }

    /**
     * Dispatches a key. `steps` is how many zoom steps it performs: the long press of the
     * QXS-001 remote zooms several at once. It is public so the HID remote reuses this
     * same rule instead of duplicating the owner-of-the-camera logic.
     */
    fun dispatch(key: HandlebarKey, steps: Int = 1) {
        val action = when (key) {
            HandlebarKey.UP -> "zoom +$steps"
            HandlebarKey.DOWN -> "zoom -$steps"
            HandlebarKey.ENTER -> "centrarse en el usuario"
            HandlebarKey.ESC -> "encuadrar la ruta"
        }
        KoveState.handlebarKey.value = "${key.name} ($action)"
        KoveLog.add("manillar", "tecla ${key.name} → $action")
        listeners.forEach { l ->
            runCatching { l(key) }.onFailure { e ->
                KoveLog.add("manillar", "${key.name} falló: ${e.message}")
            }
        }
        // The key acts on the owner of the camera. When the phone owns, the action lands
        // on the phone map and the mirror pushes it to the TFT; when the phone sleeps the
        // panel takes the action directly (no phone map to push).
        val phoneOwns = CameraMirror.phoneOwns()
        // Con la hoja del roadbook pintada en la TFT (campo 2026-12-29), UP/DOWN le mueven a ella
        // en vez de zoom a una carta que nadie ve: la regla pura vive en `RoadbookStrip`.
        val sheet = RoadbookStrip.sheetOwnsKeys(
            KoveState.tftUiMirror.value,
            PdfStripStore.strip.value != null,
            RoadbookStore.book.value != null,
        )
        repeat(steps) {
            when (key) {
                HandlebarKey.UP -> if (sheet) shiftSheet(1) else if (phoneOwns) CameraMirror.phoneZoom(true) else KoveRuntime.panel?.zoomIn()
                HandlebarKey.DOWN -> if (sheet) shiftSheet(-1) else if (phoneOwns) CameraMirror.phoneZoom(false) else KoveRuntime.panel?.zoomOut()
                HandlebarKey.ENTER -> if (phoneOwns) CameraMirror.phoneCenter() else KoveRuntime.panel?.centerOnUser()
                HandlebarKey.ESC -> KoveRuntime.frameRoute?.invoke()
            }
        }
    }
}
