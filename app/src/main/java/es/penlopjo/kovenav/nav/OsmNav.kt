package es.penlopjo.kovenav.nav

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.OsmGuide
import es.penlopjo.kovenav.core.OsmPlan
import es.penlopjo.kovenav.core.OsmRecalc
import es.penlopjo.kovenav.core.OsmSteps
import es.penlopjo.kovenav.core.OsmStop
import es.penlopjo.kovenav.core.OsmSpeak
import es.penlopjo.kovenav.core.OsmVoice
import es.penlopjo.kovenav.core.OsmVoiceState
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.RouteStore
import java.util.Locale

/**
 * The Android gate of the router guidance (P6).
 *
 * `OsmSteps` / `OsmGuide` / `OsmVoice` are pure JVM (15 unit tests, no Android). This is the
 * part that needs the phone: it speaks with `TextToSpeech`, vibrates at the near band, writes
 * the Kove card on `KoveState.tbt` (the same JSON shape `StepsDataService` sends), publishes
 * the road, and keeps the voice memory per ride.
 *
 * The voice is `QUEUE_ADD` on the same `TextToSpeech` the SDK voice uses: the SDK phrase is
 * **not flushed**, because a `STOP` would cut the SDK instruction the rider is hearing, and
 * the router phrase is a separate band, asked once per step (`OsmVoiceState`).
 *
 * The off-route ask lives here too: [OsmRecalc] is the JVM decision (how long out, when to ask
 * again, which stops are ahead), and this is the door that builds the stops from `Prediction` +
 * `RouteStore.coords` and calls [OsmRouter.request] on the 1 Hz beat. A rider who left the line
 * needs a new road, not a voice that only says they left.
 */
object OsmNav {

    const val TAG = "guia-osm"

    @Volatile private var voiceState = OsmVoiceState()
    @Volatile private var lastSpoke = -1
    @Volatile private var lastOffSpoke = -1.0
    /** The off-route memory of this ride (see [OsmRecalc.State]). */
    @Volatile private var recalc = OsmRecalc.State()
    /** The 1 Hz beat counted, so the throttle is ticks, not a clock that can jump. */
    @Volatile private var tickSecs = 0
    private var tts: TextToSpeech? = null
    private var ready = false
    private var vibrator: Vibrator? = null

    fun init(context: Context) {
        val ctx = context.applicationContext
        tts = TextToSpeech(ctx) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                tts?.language = Locale.forLanguageTag("es-ES")
                KoveLog.add(TAG, "TTS lista (es-ES)")
            } else {
                KoveLog.add(TAG, "TTS no respondió (status $status)")
            }
        }
        vibrator = try {
            (ctx.getSystemService(VibratorManager::class.java))?.defaultVibrator
        } catch (e: Exception) {
            @Suppress("DEPRECATION")
            ctx.getSystemService(Vibrator::class.java)
        }
    }

    /** The rider starts a ride guided by the router. The voice memory is reset per ride. */
    fun start(plan: OsmPlan) {
        voiceState = OsmVoiceState()
        lastSpoke = -1
        lastOffSpoke = -1.0
        recalc = OsmRecalc.State()
        tickSecs = 0
        KoveState.osmRiding.value = true
        OsmSteps.publish(plan, "empieza la guía del router")
        KoveState.requestRoutesFrame("empieza la guía del router")
        KoveLog.add(TAG, "guía del router: ${plan.steps.size} pasos, ${plan.totalMeters} m")
    }

    fun stop() {
        // The choice is the rider's Ajustes switch `Rutas solo por caminos legales` (the family,
        // `legalPathsOnly`); stopping the ride lowers the
        // riding flag only. A stop that flipped the switch made the next `Calcular` skip the
        // router request (the phone measured it on 2026-11-20: after `■`, `Calcular` answered
        // with the SDK probes and asked no road).
        KoveState.osmRiding.value = false
        KoveState.osmGuidance.value = null
        KoveLog.add(TAG, "guía del router parada")
    }

    /**
     * One 1 Hz step, called from the turn-by-turn loop with the road-snapped position.
     * It writes the card (`KoveState.tbt`), the projection (`KoveState.osmGuidance`, the camera
     * bearing), and the voice bands.
     */
    fun tick(lat: Double, lng: Double) {
        val plan = KoveState.osmPlan.value
        if (!KoveState.osmRiding.value || plan == null) return
        val g = OsmGuide.guide(plan, lat, lng) ?: return
        KoveState.osmGuidance.value = g
        KoveState.tbt.value = OsmGuide.tbtOf(plan, g)
        val sp = voiceState.plan(g)
        if (sp != null) {
            lastSpoke = sp.level
            speak(sp)
        }
        // The off-route ask: sustained off the line, the new road starts at the rider and keeps
        // the stops ahead. The ask goes out on the phone data (the Kove hotspot has no uplink),
        // and a plan that arrives changes the signature, so the guide follows the new line.
        val wps = OsmRecalc.decide(recalc, plan, g, lat, lng, stopsOf(plan), tickSecs)
        tickSecs += 1
        if (wps != null) {
            KoveLog.add(TAG, "fuera de la ruta ${g.offKm} km sostenidos: se pide el camino desde la posición (${wps.size} puntos)")
            OsmRouter.request(wps, KoveState.osmRouterHost.value, internalRecalc = true)
        }
    }

    /**
     * The route stops as [OsmRecalc] sees them: coordinates (the map pin's own, or the Places
     * `FetchPlace` that arrived) and the km each one projects at on this plan. A stop whose
     * coordinates have not arrived is skipped and counted: the rider routes between the
     * neighbours, and the log says how many stops did not enter the ask.
     */
    private fun stopsOf(plan: OsmPlan): List<OsmStop> {
        val route = KoveRuntime.route.value
        val out = ArrayList<OsmStop>()
        var dropped = 0
        for (p in route) {
            val c = OsmRecalc.manualCoord(p.placeId) ?: RouteStore.coords.value[p.placeId]
            if (c == null) {
                dropped++
                continue
            }
            out += OsmStop(p.placeId, c.first, c.second,
                RoadPois.project(plan.pts, c.first, c.second).first)
        }
        if (dropped > 0) KoveLog.add(TAG, "$dropped parada(s) sin coordenadas no entran en la petición de recargo")
        return out
    }

    private fun speak(sp: OsmSpeak) {
        if (!KoveState.voiceGuidance.value) {
            KoveLog.add(TAG, "voz callada (voz de guía off): ${sp.text}")
            return
        }
        val engine = tts
        if (engine == null || !ready) {
            KoveLog.add(TAG, "voz sin TTS: ${sp.text}")
            return
        }
        // `QUEUE_ADD`: the SDK phrase in the air is not flushed.
        engine.speak(sp.text, TextToSpeech.QUEUE_ADD, null, "kove-osm")
        KoveLog.add(TAG, "voz ${sp.level}: ${sp.text}")
        if (sp.buzz) buzz()
    }

    private fun buzz() {
        val v = vibrator ?: return
        if (v.hasVibrator()) {
            v.vibrate(VibrationEffect.createOneShot(300, VibrationEffect.DEFAULT_AMPLITUDE))
            KoveLog.add(TAG, "vibra ${lastSpoke} m")
        }
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        ready = false
    }
}
