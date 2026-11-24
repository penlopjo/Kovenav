package es.penlopjo.kovenav.core

/**
 * The rider's mark on the **left route line**: **an arrow**, not a disc.
 *
 * The rail runs **bottom-to-top** (`RouteLine.slotOf`: km 0 at the bottom, `🏁` at the top), so the
 * mark that sits at the head of the painted fill is the rider, and the direction the ride advances is
 * **up**. A disc says *where the rider is on the scale*; an arrow says *the scale is being climbed*,
 * which is what the rider reads at a glance (the request of 2026-11-29: *el punto azul de la línea,
 * cambiado por una flecha*).
 *
 * The shape is the **table**, not a painted literal: the phone canvas (Compose `Path`) and the Kove
 * panel canvas (`android.graphics.Path`) scale the same four points to the same square
 * `KoveSize.ARROW`, so the two surfaces draw one marker (rule 1, one design table).
 *
 * The arrow is the **rider**, not a mark: the marks (`🏁`, `●`, `📷`) keep their own discs, and the
 * arrow is painted at the head of the fill, so it never shares a row with a mark.
 *
 * **Physical test required**: the arrow is read at a distance on a 600x1024 TFT at 320 dpi, and the
 * head of the fill moves with the ride; the JVM checks the geometry, not the legibility.
 */
object PositionArrow {

    /**
     * The arrow polygon in the unit square (x right, y down, **pointing up**): a chevron — tip, right
     * wing, notch, left wing. The two canvas painters scale these four numbers to the marker square,
     * so the JVM rule and the painted shape are the same table.
     */
    val SHAPE: List<Pair<Float, Float>> = listOf(
        0.50f to 0.00f,
        1.00f to 0.80f,
        0.50f to 0.60f,
        0.00f to 0.80f,
    )

    /** The tip is the top of the square, and the notch is below it: the shape points up. */
    fun pointsUp(): Boolean = SHAPE.minOf { it.second } < SHAPE[2].second

    /**
     * The four points of the arrow, scaled to a `size` square whose **tip sits at** `(cx, tipY)` in the
     * canvas coordinates of one surface: the tip touches the head of the painted fill and the body
     * hangs down into the fill, so the arrow climbs the rail with the ride. The wings reach the two
     * edges of the square, so the arrow spans the rail column it is drawn in. The painter closes the
     * polygon; the core owns the shape.
     */
    fun scaled(cx: Float, tipY: Float, size: Float): List<Pair<Float, Float>> =
        SHAPE.map { (x, y) -> (cx - size / 2f + x * size) to (tipY + y * size) }
}
