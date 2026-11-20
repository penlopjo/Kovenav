package es.penlopjo.kovenav.nav

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.OsmGuide
import es.penlopjo.kovenav.core.OsmPlan
import es.penlopjo.kovenav.core.OsmSteps
import es.penlopjo.kovenav.core.OsmSpeak
import es.penlopjo.kovenav.core.OsmVoice
import es.penlopjo.kovenav.core.OsmVoiceState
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
 */
object OsmNav {

    const val TAG = "guia-osm"

    @Volatile private var voiceState = OsmVoiceState()
    @Volatile private var lastSpoke = -1
    @Volatile private var lastOffSpoke = -1.0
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
        KoveState.osmRiding.value = true
        OsmSteps.publish(plan, "empieza la guía del router")
        KoveState.requestRoutesFrame("empieza la guía del router")
        KoveLog.add(TAG, "guía del router: ${plan.steps.size} pasos, ${plan.totalMeters} m")
    }

    fun stop() {
        // The choice (`osmGuiding`) is the rider's Ajustes switch; stopping a ride lowers the
        // riding flag only. A stop that flipped the switch made the next `Calcular` skip the
        // router request: on the phone (2026-11-20, 24117RN76E), after `■` `Calcular` answered
        // with the SDK probes and asked no road to the router.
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
