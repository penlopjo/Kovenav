package es.penlopjo.kovenav.core

/**
 * The rider's position marker: **an arrow**, not Google's blue dot.
 *
 * The blue dot is Google's own layer (`isMyLocationEnabled`), and it says *where* the rider is and
 * not *where the rider is going*. The arrow carries the heading, which is the thing a rider reads
 * at 60 km/h, and the app's identity is the yellow road + the cyan action, not Google blue (see
 * `docs/design-tokens.md`: *no se pinta azul Google en ningún sitio*).
 *
 * The marker is drawn `flat` and rotated by the heading, so it is glued to the map surface: with
 * the SDK's heading-up follow camera the arrow points up the screen, and with the camera parked
 * north-up it points where the road is going. The phone map and the Kove panel map paint the same
 * [KoveState.position] + [KoveState.bearing], so one fix moves one arrow on both screens.
 *
 * The heading is a rule, not a raw number: a parked phone reports a random bearing, and an arrow
 * that spins on the spot at a stoplight is the bug the rider reads, so the heading is only taken
 * from a fix that is moving ([MIN_SPEED_MPS]) and is kept otherwise.
 *
 * **Physical test required**: the arrow, its size and its rotation are the map surface the rider
 * looks at, and the bearing of a real GPS fix is not something the JVM can feed.
 */
object PositionArrow {

    /** The speed (m/s) under which a GPS heading is noise. A phone at a stoplight reports a bearing
     *  that wanders; 1 m/s is walking pace, below the speed a bike heading is worth painting. */
    const val MIN_SPEED_MPS = 1.5f

    /** The marker is painted **above** the route pins, the trail and the SDK's road. */
    const val Z_INDEX = 10f

    /** Degrees to `[0, 360)`. A bearing of `-90` is the same heading as `270`, and the marker
     *  rotation is asked in that range. */
    fun normDeg(deg: Float): Float = ((deg % 360f) + 360f) % 360f

    /** The heading the arrow keeps: the fix's heading when the rider is moving, the one it already
     *  had when not. A fix with no speed (`speed` is 0 on a stationary GPS) never turns the arrow. */
    fun bearingOf(prev: Float, raw: Float, speedMps: Float): Float =
        if (speedMps >= MIN_SPEED_MPS) normDeg(raw) else prev

    /**
     * The arrow polygon in the unit square (x right, y down, **pointing up** = north = rotation 0):
     * a chevron — tip, right wing, notch, left wing. The bitmap painter scales these four numbers
     * to the marker square, so the JVM rule and the painted shape are the same table.
     */
    val SHAPE: List<Pair<Float, Float>> = listOf(
        0.50f to 0.06f,
        0.86f to 0.86f,
        0.50f to 0.66f,
        0.14f to 0.86f,
    )

    /** The tip is the top of the square, and the notch is below it: the shape points up. */
    fun pointsUp(): Boolean = SHAPE.minOf { it.second } < SHAPE[2].second
}
