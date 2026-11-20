package es.penlopjo.kovenav.core

/**
 * The glyph inside the phone guidance card.
 *
 * The phone card has two sources: the SDK TBT payload (`maneuver` is a Google maneuver int, mapped
 * to the Kove HUD icon through [es.penlopjo.kovenav.kove.KoveProtocol.koveIcon]) and the router TBT
 * payload (no SDK maneuver, the router step icon is the Kove HUD icon id). When the SDK sends a
 * bitmap, the card shows the bitmap; when the router has no bitmap, the instruction text is the
 * source of the arrow.
 *
 * The mapping is one table so the JVM test can read the same glyph the phone card paints. The
 * Kove icon ids are the table [OsmSteps.icon] already uses: 1 left, 2 right, 3 slight left,
 * 4 slight right, 7 u-turn, 8 roundabout, 11 destination, 0 straight/nothing.
 */
object GuidanceArrow {

    fun iconOfText(text: String): Int {
        val t = text.lowercase()
        return when {
            "rotonda" in t -> 8
            "sentido" in t -> 7
            "recto" in t -> 0
            "llega" in t || "destino" in t -> 11
            "izquierda" in t -> 1
            "derecha" in t -> 2
            else -> 0
        }
    }

    fun glyphOf(icon: Int): String = when (icon) {
        1 -> "←"
        2 -> "→"
        3 -> "↖"
        4 -> "↗"
        7 -> "↩"
        8 -> "◯"
        11 -> "🏁"
        else -> "↑"
    }
}
