package es.penlopjo.kovenav.mirror

import android.os.SystemClock
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import java.util.Locale

internal data class TftFrameSample(
    val timeMs: Long,
    val path: String,
    val encoded: Long,
    val bytes: Long,
    val painted: Int?,
    val producer: Any? = null,
)

internal data class TftFrameInterval(
    val elapsedMs: Long,
    val encoded: Long,
    val bytes: Long,
    val painted: Int?,
)

internal class TftFrameDiagnostics {
    private var previous: TftFrameSample? = null

    fun sample(current: TftFrameSample): TftFrameInterval? {
        val old = previous
        previous = current
        if (old == null || current.timeMs <= old.timeMs ||
            current.encoded < old.encoded || current.bytes < old.bytes) return null
        val painted = if (current.path == old.path && current.producer != null &&
            current.producer === old.producer && current.painted != null &&
            old.painted != null && current.painted >= old.painted) current.painted - old.painted else null
        return TftFrameInterval(current.timeMs - old.timeMs, current.encoded - old.encoded,
            current.bytes - old.bytes, painted)
    }

    fun reset() { previous = null }
}

internal fun MirrorService.logFrameDiagnostics() {
    val enc = encoder ?: return
    val interval = frameDiagnostics.sample(
        TftFrameSample(SystemClock.elapsedRealtime(), mode, KoveState.frames.value,
            KoveState.bytesSent.value, enc.paintedFrames, enc.paintProducer),
    ) ?: return
    val paint = interval.painted?.let {
        String.format(Locale.US, "%d (%.1f/s)", it, it * 1000.0 / interval.elapsedMs)
    } ?: "no comparable (ventana, transición o reinicio)"
    KoveLog.add(
        "TFT",
        "medida ${interval.elapsedMs} ms · camino=$mode · vídeo=${KoveState.videoConnected.value} · " +
            "control=${KoveState.controlConnected.value} · GL nuevos=$paint · " +
            "salidas del códec=${interval.encoded} (incluye repetidos) · bytes escritos=${interval.bytes} · " +
            "bits=${enc.currentBitFactor} · clave=${enc.currentKeyframes} s",
    )
}
