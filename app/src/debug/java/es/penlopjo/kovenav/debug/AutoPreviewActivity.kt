package es.penlopjo.kovenav.debug

import android.app.Activity
import android.graphics.Color
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.mirror.AutoPreviewTap

/**
 * Banco de depuración (solo debug): pinta en la pantalla del teléfono el frame de Android Auto
 * ya decodificado, sin hacer falta la TFT. Se lanza con:
 *
 * `adb shell am start -n es.penlopjo.kovenav/.debug.AutoPreviewActivity`
 *
 * Lee [AutoPreviewTap]: el enlace autónomo deja ahí su último frame decodificado **haya o no
 * pintado a dónde**, porque en la mesa la TFT es la puerta normal y el frame no tiene a dónde ir.
 * El motivo del banco es el diagnóstico del mando (2026-12-07): pulsar ▲▼● en el manillar mirando
 * esta pantalla para comprobar qué entrada navega de verdad el contenido proyectado.
 *
 * La pantalla se queda con el último frame aunque el enlace falle (la referencia del tap no se
 * limpia en la parada): así se ve la UI donde se quedó al caerse. La línea de estado nombra el
 * estado del enlace y el número de frame, la misma cifra que cuenta el pintado.
 */
class AutoPreviewActivity : Activity() {
    private lateinit var image: ImageView
    private lateinit var cue: TextView
    private lateinit var status: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var shown = -1L

    private val tick = object : Runnable {
        override fun run() {
            val tap = AutoPreviewTap
            val frame = tap.frame
            if (frame != null && frame.number != shown && !frame.bitmap.isRecycled) {
                shown = frame.number
                image.setImageBitmap(frame.bitmap)
            }
            // OSD del mando (banco 2026-12-07): ▲▼ que atiende el volumen del sistema dejan un
            // cue en RemoteControlManager; la marca se pinta sobre el frame unos 2 s, porque en
            // la moto el rider lee la TFT y la barra del teléfono no se ve allí.
            val cueAge = System.currentTimeMillis() - RemoteControlManager.volumeCueAt
            if (RemoteControlManager.volumeCueDir != 0 && cueAge < 2000) {
                val am = getSystemService(AUDIO_SERVICE) as? AudioManager
                val max = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
                val pct = if (max > 0) (am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0) * 100 / max else 0
                val arrow = if (RemoteControlManager.volumeCueDir > 0) "▲" else "▼"
                cue.text = "$arrow volumen $pct%"
                cue.visibility = View.VISIBLE
            } else {
                cue.visibility = View.GONE
            }
            val link = tap.link
            status.text = if (link == null) {
                "sin enlace autónomo: enciende Android Auto en Ajustes e Iniciar mirroring"
            } else {
                val error = link.lastError.takeIf { it.isNotEmpty() }
                "${link.state} · frame ${frame?.number ?: "—"}" +
                    (error?.let { " · $it" } ?: "") + " · pulsa ▲▼● en el manillar"
            }
            handler.postDelayed(this, 300L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        image = ImageView(this).apply {
            setBackgroundColor(Color.BLACK)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }
        cue = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(0xB0000000.toInt())
            setPadding(24, 12, 24, 12)
            textSize = 22f
            gravity = Gravity.CENTER
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
        }
        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(16, 12, 16, 12)
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            addView(
                FrameLayout(this@AutoPreviewActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
                    )
                    addView(image)
                    addView(cue)
                },
            )
            addView(status)
        })
    }

    override fun onResume() {
        super.onResume()
        handler.post(tick)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
    }
}