package es.penlopjo.kovenav.core

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Todo T0.5: el avisador común de voz y vibración, extraído de [RadarWatch] **sin cambiar
 * el comportamiento del radar**. Lo usa el radar (bandas 500/200 m) y lo usarán los avisos
 * nuevos (curvas de T2.6, velocidad…) sin repetir su propio TTS y vibrador.
 *
 * Dos reglas (puras, fijadas en `RideAlerterTest`):
 * - **El interruptor de voz manda**: con [KoveState.voiceGuidance] apagado no se habla. El
 *   buecer **no** mira el interruptor (el radar lo avisa con las dos vías: voz para el
 *   oído, buecer para los guantes y el bolsillo).
 * - **Cada aviso nuevo se dice una vez por episodio**: el key de episodio (`radar:<id>:<banda>`,
 *   `curva:<id>`…) que ya se dijo no se repite; [resetEpisodes] lo limpia cuando la ruta
 *   cambia, porque el mismo radar en otra ruta es un episodio nuevo.
 *
 * La voz va en `QUEUE_ADD` **detrás** de la voz de la guía del SDK (nunca la limpia: el
 * giro del SDK pesa más que el aviso). El buecer necesita el permiso `VIBRATE`.
 */
object RideAlerter {

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var vibrator: Vibrator? = null

    /** Los keys de episodio ya anunciados: cada aviso nuevo se dice una vez. */
    private val said = HashSet<String>()

    /** Se construye al arrancar la app: el init del TTS es asíncrono y necesita la voz es-ES. */
    fun init(context: Context) {
        runCatching {
            vibrator = (context.applicationContext.getSystemService(VibratorManager::class.java))?.defaultVibrator
        }.onFailure { e -> KoveLog.add("aviso", "vibrador no disponible: ${e.message}") }
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (!ttsReady) {
                    KoveLog.add("aviso", "el teléfono no tiene voz TTS: los avisos sólo se ven, no se anuncian")
                    return@TextToSpeech
                }
                runCatching {
                    // `Locale("es","ES")` está deprecado; el language tag es la forma que Android
                    // quiere para el TTS, y coge la voz en español que tenga el teléfono.
                    tts?.language = Locale.forLanguageTag("es-ES")
                }
                KoveLog.add("aviso", "voz de avisos lista (${tts?.voice?.name ?: "voz del sistema"})")
            }
        }.onFailure { e -> KoveLog.add("aviso", "TextToSpeech no se ha podido crear: ${e.message}") }
    }

    /**
     * Dice [text] si el interruptor de voz está encendido y el episodio no se ha dicho ya.
     * Responde si habló de verdad (para quien quiera saberlo en el log).
     */
    fun speak(text: String, episode: String): Boolean {
        if (!shouldAlert(KoveState.voiceGuidance.value, said, episode)) return false
        said += episode
        val t = tts ?: return false
        if (!ttsReady) return false
        // QUEUE_ADD: el aviso va **detrás** de la voz de giro del SDK, nunca encima.
        runCatching { t.speak(text, TextToSpeech.QUEUE_ADD, null, "kove-alert") }
            .onFailure { e -> KoveLog.add("aviso", "anunciar el aviso falló: ${e.message}") }
        return true
    }

    /** El buecer del aviso: un pulso de 350 ms. No mira el interruptor de voz. */
    fun buzz() {
        val v = vibrator ?: return
        runCatching {
            if (v.hasVibrator()) v.vibrate(VibrationEffect.createOneShot(350, VibrationEffect.DEFAULT_AMPLITUDE))
        }.onFailure { e -> KoveLog.add("aviso", "vibrar el aviso falló: ${e.message}") }
    }

    /** La ruta cambió o el viaje terminó: la memoria de episodios se cae. */
    fun resetEpisodes() {
        said.clear()
    }

    /** Lo llama quien posee el TTS: un TTS muerto deja la app con fuga. */
    fun shutdown() {
        runCatching { tts?.stop(); tts?.shutdown() }
        tts = null
        ttsReady = false
    }
}

/**
 * La regla pura del avisador: el aviso se dice con el interruptor de voz encendido **y** el
 * episodio [`episode`] sin decir. Pura para que la prueba JVM la camine sin TTS ni Android.
 */
fun shouldAlert(voiceOn: Boolean, alreadySaid: Set<String>, episode: String): Boolean =
    voiceOn && episode !in alreadySaid