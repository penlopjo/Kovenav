package es.penlopjo.kovenav.mirror

/** Keys are ordered from least to most recently used. The visible set wins over prefetch. */
internal fun tileEvictions(
    entries: List<Pair<String, Int>>,
    protected: Set<String>,
    maxBytes: Long,
): List<String> {
    var bytes = entries.sumOf { it.second.toLong() }
    val removed = mutableListOf<String>()
    for (keepVisible in listOf(true, false)) {
        for ((key, size) in entries) {
            if (bytes <= maxBytes) return removed
            if (keepVisible && key in protected) continue
            if (!keepVisible && key !in protected) continue
            removed.add(key)
            bytes -= size
        }
    }
    return removed
}
