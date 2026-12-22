package es.penlopjo.kovenav.debug

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.withClip
import es.penlopjo.kovenav.ui.theme.CartDarkGray
import es.penlopjo.kovenav.ui.theme.CartWhite
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace

/** A temporary instrumented-test display, never a rider-facing map. */
class MapTilesProbeActivity : Activity() {
    private var animatedMap: AnimatedProbeMap? = null
    private var liveMap: LiveMapProbeView? = null
    private var liveCredit: TextView? = null
    private var tiledMap: TiledMapProbeView? = null
    private var tiledCredit: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    fun show(frame: Bitmap, attribution: String) {
        val image = ImageView(this).apply {
            setImageBitmap(frame)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Mapa de prueba"
        }
        showMap(image, attribution)
    }

    fun showAnimated(frame: Bitmap, attribution: String) {
        val map = AnimatedProbeMap(frame)
        animatedMap = map
        showMap(map, attribution)
    }

    fun animationStats(): AnimationStats = requireNotNull(animatedMap).stats()

    fun allowScreenOff() {
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    fun showLive(frame: Bitmap, attribution: String) {
        val map = LiveMapProbeView(this, frame)
        liveMap = map
        liveCredit = showMap(map, attribution)
    }

    fun livePosition(): LiveMapProbeView.Position = requireNotNull(liveMap).position()

    fun updateLive(frame: Bitmap, attribution: String, position: LiveMapProbeView.Position) {
        requireNotNull(liveCredit).text = attribution
        requireNotNull(liveMap).update(frame, position)
    }

    fun liveStats(): LiveMapProbeView.Stats = requireNotNull(liveMap).stats()

    fun showTiled(frame: Bitmap, attribution: String, left: Float, top: Float) {
        val map = TiledMapProbeView(this, frame, left, top)
        tiledMap = map
        tiledCredit = showMap(map, attribution)
    }

    fun tiledPosition(): TiledMapProbeView.Snapshot = requireNotNull(tiledMap).position()

    fun updateTiled(frame: Bitmap, attribution: String, left: Float, top: Float) {
        requireNotNull(tiledCredit).text = attribution
        requireNotNull(tiledMap).update(frame, left, top)
    }

    fun tiledStats(): TiledMapProbeView.Stats = requireNotNull(tiledMap).stats()

    private fun showMap(map: View, attribution: String): TextView {
        val padding = (KoveSpace.SM * resources.displayMetrics.density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(CartDarkGray.toArgb())
        }
        container.addView(map, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        fun credit(text: String) = TextView(this).apply {
            this.text = text
            textSize = KoveSp.META
            setTextColor(CartWhite.toArgb())
            setPadding(padding, 0, padding, 0)
            gravity = Gravity.END
        }
        container.addView(credit("Google Maps"))
        val attributionView = credit(attribution)
        container.addView(attributionView)
        setContentView(container)
        return attributionView
    }

    data class AnimationStats(val draws: Int, val progress: Float, val p90IntervalMs: Long)

    private inner class AnimatedProbeMap(private val frame: Bitmap) : View(this) {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val source = RectF()
        private val destination = RectF()
        private val intervals = mutableListOf<Long>()
        private var start = 0L
        private var last = 0L
        private var progress = 0f
        private var draws = 0

        init {
            contentDescription = "Mapa de prueba animado"
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val now = SystemClock.elapsedRealtime()
            if (start == 0L) start = now
            if (last != 0L) intervals.add(now - last)
            last = now
            draws++
            progress = ((now - start).toFloat() / 15_000f).coerceIn(0f, 1f)

            val zoom = 1f + 0.4f * progress
            val sourceWidth = frame.width / zoom
            val sourceHeight = frame.height / zoom
            val left = (frame.width - sourceWidth) * progress
            val top = (frame.height - sourceHeight) * progress
            source.set(left, top, left + sourceWidth, top + sourceHeight)
            val scale = minOf(width / sourceWidth, height / sourceHeight)
            val displayWidth = sourceWidth * scale
            val displayHeight = sourceHeight * scale
            val x = (width - displayWidth) / 2f
            val y = (height - displayHeight) / 2f
            destination.set(x, y, x + displayWidth, y + displayHeight)
            canvas.withClip(destination) {
                canvas.translate(destination.left, destination.top)
                canvas.scale(scale, scale)
                canvas.drawBitmap(frame, -source.left, -source.top, paint)
            }
            if (progress < 1f) postInvalidateOnAnimation()
        }

        fun stats(): AnimationStats {
            val sorted = intervals.sorted()
            val p90 = if (sorted.isEmpty()) 0L else sorted[((sorted.size - 1) * 0.9).toInt()]
            return AnimationStats(draws, progress, p90)
        }
    }
}
