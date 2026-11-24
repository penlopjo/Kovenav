package es.penlopjo.kovenav.core

/**
 * The announcement of `● largo` as a **burst**: words with a life.
 *
 * The rider's reading of 2026-11-24 (with the frames already reaching the bike,
 * `tmp/field/2026-11-24-toast-tft`): *what I see on the TFT is a fixed panel, not a toast. I need that
 * announcement to sit **over** the rest of the elements and last a small time*. The mode card that
 * answered the press was a band slot: it stayed on the band, paid a row, pushed the radar card, the
 * layers sheet, the tile column and the pill down, and the rider read a panel that never left.
 *
 * A **burst** is the shape the rider asked for:
 * - the words come from the core door (`RemoteControlManager.modeCardLines`, the same door the phone
 *   Toast reads, rule 3),
 * - they are **superimposed**: the painted panel draws them last, over the band, on a canvas layer, so
 *   no card pays a slot and no column moves,
 * - they have a **life**: [LIFE_MS] milliseconds, and after that the panel repaints without them. A
 *   fixed panel is a control the rider has to dismiss; a toast the rider reads and forgets,
 * - **one burst at a time**: a new press replaces the words of the previous one (no queue, no two
 *   announcements in one slot), and the burst registers no ring key (rule 2): the mode is not a control
 *   `●` actuates, so there is nothing to ring.
 *
 * The life is a state number, not a `Handler` in the panel: the panel posts the expiry, and the rule
 * answers `visible` with the time it is asked, so the JVM test reads the burst with the same numbers.
 */
data class ModeBurst(val title: String, val keys: String, val bornMs: Long, val lifeMs: Int)

object ModeBurstRules {
    /** The life the field asked for. The phone Toast is Android's `LENGTH_SHORT` (2000 ms), so the
     *  painted Kove answer of the same press is the same small time: the rider reads it with gloves, and
     *  the band is free again on the next press. */
    const val LIFE_MS = 2000

    /** The small time is bounded: below [MIN_LIFE_MS] the rider with gloves on the move cannot read a
     *  row of letters, above [MAX_LIFE_MS] the announcement is a fixed panel again. */
    const val MIN_LIFE_MS = 1200
    const val MAX_LIFE_MS = 3000

    /** The burst is painted **while it lives**: the panel asks with the clock it has, so a burst that
     *  has expired is not drawn and the band is the band of the ride. */
    fun visible(b: ModeBurst?, nowMs: Long): Boolean = b != null && nowMs - b.bornMs < b.lifeMs

    /** How much of the life is spent (0 at the press, 1 at the expiry): the panel has no animation, so
     *  this is the number the JVM test reads, not a visual. */
    fun progress(b: ModeBurst?, nowMs: Long): Float =
        if (b == null) 1f else ((nowMs - b.bornMs).toFloat() / b.lifeMs).coerceIn(0f, 1f)

    /** The words of a press, with the life of the burst. The two lines are the same words the Toast
     *  says, cut to the width the painted card can print. */
    fun burst(title: String, keys: String, bornMs: Long): ModeBurst =
        ModeBurst(title, keys, bornMs, LIFE_MS)
}
