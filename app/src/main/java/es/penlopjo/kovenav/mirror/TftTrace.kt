package es.penlopjo.kovenav.mirror

import android.os.Trace

internal inline fun <T> tftTrace(name: String, block: () -> T): T {
    Trace.beginSection(name)
    try {
        return block()
    } finally {
        Trace.endSection()
    }
}
