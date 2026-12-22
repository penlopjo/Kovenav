package es.penlopjo.kovenav.debug

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import es.penlopjo.kovenav.R
import es.penlopjo.kovenav.core.RemoteCursor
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
    private lateinit var cursor: android.view.View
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
                cue.text = getString(R.string.volume_cue, arrow, pct)
                cue.visibility = View.VISIBLE
            } else {
                cue.visibility = View.GONE
            }
            // El cursor del modo AA (RemoteCursor): un anillo sobre el frame en sus
            // coordenadas de decodificado, dentro del rectángulo letterbox del FIT_CENTER.
            if (RemoteCursor.active && frame != null && !frame.bitmap.isRecycled && image.width > 0) {
                val bmp = frame.bitmap
                val s = minOf(image.width.toFloat() / bmp.width, image.height.toFloat() / bmp.height)
                val ox = (image.width - bmp.width * s) / 2f
                val oy = (image.height - bmp.height * s) / 2f
                val r = cursor.width / 2
                (cursor.layoutParams as FrameLayout.LayoutParams).let { lp ->
                    lp.gravity = Gravity.NO_GRAVITY
                    lp.marginStart = (ox + RemoteCursor.x * s - r).toInt()
                    lp.topMargin = (oy + RemoteCursor.y * s - r).toInt()
                    cursor.layoutParams = lp
                }
                cursor.visibility = View.VISIBLE
            } else {
                cursor.visibility = View.GONE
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
        cursor = android.view.View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x55000000)
                setStroke(5, Color.WHITE)
            }
            layoutParams = FrameLayout.LayoutParams(56, 56).apply {
                gravity = Gravity.NO_GRAVITY
            }
            visibility = View.GONE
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
                    addView(cursor)
                    addView(cue)
                },
            )
            addView(status)
        })
    }

    // El ● del mando llega a la ventana en foco (dumpsys media_session 2026-12-07:
    // «Media button session is null», las teclas caen en la ventana); la preview es la ventana
    // en foco en el banco, así que responde por la misma puerta que MainActivity y
    // MapPreviewActivity -- sin esto el ● doble del modo cursor no tenía a quién llegar.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (RemoteControlManager.windowKey(event)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (RemoteControlManager.windowKey(event)) return true
        return super.onKeyUp(keyCode, event)
    }

    // Banco 2026-12-07 19:55: al abrir una app con ●, gearhead lanza su GhostActivity en una
    // pantalla virtual y el foco de teclas pasa allí; el mando muere hasta que se toca el
    // teléfono. La preview recupera el foco sola (misma intent que `am start`).
    private val regainFocus = object : Runnable {
        override fun run() {
            if (hasWindowFocus() || isFinishing) return
            es.penlopjo.kovenav.core.KoveLog.add("mando", "foco perdido (Android Auto lo tomó): la vista lo recupera")
            startActivity(
                android.content.Intent(this@AutoPreviewActivity, AutoPreviewActivity::class.java)
                    .addFlags(
                        android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                            android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP,
                    ),
            )
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        handler.removeCallbacks(regainFocus)
        if (!hasFocus) handler.postDelayed(regainFocus, 400L)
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