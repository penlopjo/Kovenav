package es.penlopjo.kovenav.nav

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.TbtInfo
import es.penlopjo.kovenav.core.withKnownTotals
import es.penlopjo.kovenav.kove.KoveProtocol
import com.google.android.libraries.mapsplatform.turnbyturn.TurnByTurnManager
import com.google.android.libraries.mapsplatform.turnbyturn.model.NavInfo
import org.json.JSONObject
import kotlinx.coroutines.flow.update

/**
 * Receives the turn-by-turn "steps data" the Navigation SDK pushes (the SDK has no
 * public maneuver API on `Navigator`, the bound Messenger is the source).
 *
 * The payload is read with the SDK's own decoder, [TurnByTurnManager.readNavInfoFromBundle],
 * which unpacks the current step (maneuver, road, instruction), the distance to the
 * step and the remaining time/distance to the destination. That is stable across SDK
 * versions; the bundle key names are obfuscated, so the first payload's keys are
 * logged ([KoveState.stepsKeys]) and a legacy key-by-key parse is kept as fallback.
 *
 * The Kove HUD icon ids are not published, so `KoveProtocol.koveIcon` is tuned with
 * the maneuver values this service logs on the bike.
 */
class StepsDataService : Service() {

    private val tbt by lazy { TurnByTurnManager.createInstance() }
    private var lastStepAvailable: Boolean? = null
    private val messenger = Messenger(Handler(Looper.getMainLooper()) { message: Message ->
        if (message.what == TurnByTurnManager.MSG_NAV_INFO) {
            receiveNavInfo(message.data)
            true
        } else {
            KoveLog.add("steps", "mensaje del SDK no reconocido: ${message.what}")
            false
        }
    })

    private fun receiveNavInfo(extras: Bundle) {
        // The SDK can send the first step before navRunning is set after startGuidance().
        if (KoveState.osmRiding.value ||
            (!KoveState.navRunning.value && KoveRuntime.nav?.navigator?.isGuidanceRunning != true)
        ) return
        val keys = extras.keySet().toList()
        if (KoveState.stepsKeys.value != keys) {
            KoveState.stepsKeys.value = keys
            KoveLog.add("steps", "Keys: $keys")
        }
        val tbtInfo = parseNavInfo(extras) ?: parseLegacy(extras)
        if (tbtInfo != null) {
            KoveState.tbt.update { previous -> tbtInfo.withKnownTotals(previous) }
            // The maneuver number is what the Kove HUD icon table needs, so the field
            // log has it without a PC.
            if (tbtInfo.maneuver >= 0) {
                KoveLog.add(
                    "steps",
                    "maneuver=${tbtInfo.maneuver} → icono Kove ${KoveProtocol.koveIcon(tbtInfo.maneuver)} " +
                        "· ${tbtInfo.road} · ${tbtInfo.distanceToStepMeters} m",
                )
            }
            KoveRuntime.tbtSender?.invoke()
        }
        // The 1 Hz feed is also the moment the SDK knows how much of the route has
        // been driven: the gray line Google Maps leaves behind is read here, so the
        // map keeps the trail of the ride without polling the navigator.
        if (KoveState.navRunning.value) {
            val traveled = KoveRuntime.nav?.traveledRoute().orEmpty()
            if (traveled.size > 1 && traveled != KoveState.traveledRoute.value) {
                KoveState.traveledRoute.value = traveled
            }
        }
    }

    /** SDK's official decoder: NavInfo has the current step and the path totals. */
    private fun parseNavInfo(extras: Bundle): TbtInfo? {
        val nav: NavInfo = try {
            tbt.readNavInfoFromBundle(extras)
        } catch (e: Exception) {
            KoveLog.add("steps", "readNavInfoFromBundle rechazó el bundle: ${e.message}")
            return null
        }
        val step = nav.currentStep
        val distance = nav.distanceToCurrentStepMeters ?: step?.distanceFromPrevStepMeters
        val road = step?.fullRoadName?.takeIf { it.isNotEmpty() } ?: step?.simpleRoadName.orEmpty()
        if (lastStepAvailable != (step != null)) {
            lastStepAvailable = step != null
            KoveLog.add("steps", "actualización SDK: paso ${if (step != null) "disponible" else "sin datos"} · estado ${nav.navState}")
        }
        return TbtInfo(
            maneuver = step?.maneuver ?: -1,
            road = road,
            distanceToStepMeters = distance ?: -1,
            remainingMeters = nav.distanceToDestinationMeters ?: -1,
            remainingSeconds = nav.timeToDestinationSeconds ?: -1,
            guidanceText = step?.fullInstructionText.orEmpty(),
            // The real Google Maps arrow, rendered by the SDK (BITMAP step images).
            maneuverIcon = step?.maneuverBitmap,
        )
    }

    /** Fallback for bundles the SDK decoder does not accept. */
    private fun parseLegacy(extras: Bundle): TbtInfo? {
        val distance = firstInt(extras, "distanceToCurrentStepMeters")
        val road = firstString(extras, "currentRoadName")
        val maneuver = firstInt(extras, "maneuver")
        val payload = firstString(extras, "steps")
        var parsed: TbtInfo? = null
        if (payload != null) {
            try {
                val o = JSONObject(payload)
                parsed = TbtInfo(
                    maneuver = o.optInt("maneuver", maneuver ?: -1),
                    road = o.optString("road", road ?: ""),
                    distanceToStepMeters = o.optInt("distance", distance ?: -1),
                )
            } catch (_: Exception) {
                // The step payload is not JSON; ignore.
            }
        }
        if (parsed == null && (distance != null || road != null)) {
            parsed = TbtInfo(
                maneuver = maneuver ?: -1,
                road = road ?: "",
                distanceToStepMeters = distance ?: -1,
            )
        }
        return parsed
    }

    private fun firstInt(bundle: Bundle, key: String): Int? {
        val v = bundle.get(key) ?: return null
        return when (v) {
            is Int -> v
            is Long -> v.toInt()
            is Double -> v.toInt()
            is String -> v.toIntOrNull()
            else -> null
        }
    }

    private fun firstString(bundle: Bundle, key: String): String? = bundle.get(key) as? String

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    /**
     * Cerrar la aplicación desde recientes termina la navegación: este servicio es el que mantiene
     * viva la guía del router con la pantalla apagada, y [es.penlopjo.kovenav.mirror.MirrorService]
     * no siempre está corriendo (si ya había parado, su `onTaskRemoved` no llega a ninguna parte).
     * La regla completa y su línea de log viven en `docs/tft-feed.md`.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        KoveLog.add("svc", "la aplicacion se cerro desde recientes: la navegacion termina")
        KoveRuntime.nav?.stopNavigation()
        stopSelf()
    }
}
