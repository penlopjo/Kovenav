package es.penlopjo.kovenav.debug

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import androidx.core.graphics.withClip

class LiveMapProbeView(context: Context, initial: Bitmap) : View(context) {
    data class Position(val x: Float, val y: Float, val progress: Float)
    data class Stats(val draws: Int, val progress: Float, val intervalP90Ms: Long, val uncoveredDraws: Int)

    private var frame = initial
    private var anchor = Position(0f, 0f, 0f)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val intervals = mutableListOf<Long>()
    private val start = SystemClock.elapsedRealtime()
    private var lastDraw = 0L
    private var draws = 0
    private var uncoveredDraws = 0

    init {
        contentDescription = "Mapa de prueba con desplazamiento simulado"
    }

    fun position(): Position {
        val progress = ((SystemClock.elapsedRealtime() - start) / 20_000f).coerceIn(0f, 1f)
        return Position(700f * progress, 140f * progress, progress)
    }

    fun update(next: Bitmap, position: Position) {
        frame = next
        anchor = position
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = SystemClock.elapsedRealtime()
        if (lastDraw != 0L) intervals.add(now - lastDraw)
        lastDraw = now
        draws++
        val position = position()
        val dx = anchor.x - position.x
        val dy = anchor.y - position.y
        if (dx != 0f || dy != 0f) uncoveredDraws++
        val scale = minOf(width.toFloat() / frame.width, height.toFloat() / frame.height)
        val left = (width - frame.width * scale) / 2f
        val top = (height - frame.height * scale) / 2f
        canvas.withClip(left, top, left + frame.width * scale, top + frame.height * scale) {
            canvas.translate(left, top)
            canvas.scale(scale, scale)
            canvas.drawBitmap(frame, dx, dy, paint)
        }
        if (position.progress < 1f) postInvalidateOnAnimation()
    }

    fun stats(): Stats {
        val sorted = intervals.sorted()
        val p90 = if (sorted.isEmpty()) 0L else sorted[((sorted.size - 1) * 0.9).toInt()]
        return Stats(draws, position().progress, p90, uncoveredDraws)
    }
}
