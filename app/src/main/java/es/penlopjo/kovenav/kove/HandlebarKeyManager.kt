package es.penlopjo.kovenav.kove

import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArraySet

/**
 * The handlebar remote of the Kove 800X. The TFT sends key presses over BLE as
 * `{"msg_id":27,"func":"MUSIC","act":"control","status":N}` (the same payload comes
 * with `func` KEY/MEDIA and `act` key), where status is 0 ESC, 1 ENTER, 2 UP, 3 DOWN.
 *
 * The phone UI lives on the phone, which the rider does not touch while riding, so
 * these keys are the only controls on the road. They act on the TFT panel: UP/DOWN
 * zoom the map, ENTER re-centres on the rider, ESC frames the whole route.
 */
enum class HandlebarKey { ESC, ENTER, UP, DOWN }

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

    private fun dispatch(key: HandlebarKey) {
        val action = when (key) {
            HandlebarKey.UP -> "zoom +1"
            HandlebarKey.DOWN -> "zoom -1"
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
        // The panel is the default consumer; when no panel is alive the keys are only
        // logged, which is what the rider sees on the phone UI.
        when (key) {
            HandlebarKey.UP -> KoveRuntime.panel?.zoomIn()
            HandlebarKey.DOWN -> KoveRuntime.panel?.zoomOut()
            HandlebarKey.ENTER -> KoveRuntime.panel?.centerOnUser()
            HandlebarKey.ESC -> KoveRuntime.frameRoute?.invoke()
        }
    }
}
