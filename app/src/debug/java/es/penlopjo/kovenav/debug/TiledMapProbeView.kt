package es.penlopjo.kovenav.debug

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import androidx.core.graphics.withClip

class TiledMapProbeView(context: Context, initial: Bitmap, initialLeft: Float, initialTop: Float) : View(context) {
    data class Snapshot(val x: Float, val y: Float, val progress: Float)
    data class Stats(val draws: Int, val progress: Float, val intervalP90Ms: Long, val uncoveredDraws: Int)

    private var frame = initial
    private var left = initialLeft
    private var top = initialTop
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val intervals = mutableListOf<Long>()
    private val start = SystemClock.elapsedRealtime()
    private var lastDraw = 0L
    private var draws = 0
    private var uncoveredDraws = 0

    init {
        contentDescription = "Mapa de prueba con teselas visibles"
    }

    fun position(): Snapshot {
        val progress = ((SystemClock.elapsedRealtime() - start) / 20_000f).coerceIn(0f, 1f)
        return Snapshot(700f * progress, 140f * progress, progress)
    }

    fun update(next: Bitmap, nextLeft: Float, nextTop: Float) {
        frame = next
        left = nextLeft
        top = nextTop
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = SystemClock.elapsedRealtime()
        if (lastDraw != 0L) intervals.add(now - lastDraw)
        lastDraw = now
        draws++
        val camera = position()
        val x = left - camera.x
        val y = top - camera.y
        if (x > 0f || y > 0f || x + frame.width < 600f || y + frame.height < 1024f) {
            uncoveredDraws++
        }
        val scale = minOf(width / 600f, height / 1024f)
        val screenLeft = (width - 600f * scale) / 2f
        val screenTop = (height - 1024f * scale) / 2f
        canvas.withClip(screenLeft, screenTop, screenLeft + 600f * scale, screenTop + 1024f * scale) {
            canvas.translate(screenLeft, screenTop)
            canvas.scale(scale, scale)
            canvas.drawBitmap(frame, x, y, paint)
        }
        if (camera.progress < 1f) postInvalidateOnAnimation()
    }

    fun stats(): Stats {
        val sorted = intervals.sorted()
        val p90 = if (sorted.isEmpty()) 0L else sorted[((sorted.size - 1) * 0.9).toInt()]
        return Stats(draws, position().progress, p90, uncoveredDraws)
    }
}
