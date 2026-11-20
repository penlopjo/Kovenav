package es.penlopjo.kovenav.core

/**
 * The rule that says whether the phone has a guidance card to paint.
 *
 * The SDK card is the SDK's own UI; the app card is the card the rider sees when the SDK card
 * is not on the screen, and it uses the same `KoveState.tbt` payload the Kove HUD gets. A card
 * with no step is not a card: the stop square and the progress bar are not guidance.
 *
 * The rule is one function so `PhoneMapScreen` and its test read the same door: `navRunning`
 * opens it, and the TBT payload says whether there is a step to show.
 */
object GuidanceCard {

    /** A TBT payload can be the SDK payload (`maneuver >= 0`), the router payload
     *  (`guidanceText` non-blank, `maneuver = -1`), or both. If none of them says a step, the
     *  card would paint a blank square over the map, so the door stays closed. */
    fun visible(navRunning: Boolean, guidanceText: String, maneuver: Int, distanceToStepMeters: Int): Boolean =
        navRunning && (
            guidanceText.isNotBlank() ||
                maneuver >= 0 ||
                distanceToStepMeters >= 0
        )
}
