package es.penlopjo.kovenav.core

/**
 * The UI rule for an **internal** recalculation: a route that changes without the rider asking for
 * that change.
 *
 * The SDK reroutes on its own when the rider leaves the line, and the router guide recalculates when
 * the rider has been off the line for 8 s (`OsmRecalc`). A route card that was open for the old road
 * must not keep painting the old instructions, so it is hidden. The route line is the progress surface
 * that survives: it is repainted against the new road, not against the stale TBT, so the rider keeps
 * seeing where the ride is going.
 *
 * A user request (`Calcular`, `Seguir`, a route row, `🛣`) is not internal, so this rule does not close
 * the card for it. Planning is not guidance: a planning probe may repaint the route line, but the card
 * stays where the rider left it.
 */
object RouteRecalcUi {
    /** What the recalculation does to the two route surfaces. `publishEnvelope` is the road door:
     *  when true, the new SDK road must be read into `KoveState.routeEnvelope` so the line, the
     *  corridor, the radar projection and the framing get the new geometry. */
    data class Decision(
        val hideCard: Boolean,
        val lineVisible: Boolean,
        val publishEnvelope: Boolean,
        val log: String,
    )

    /** **The state of the two route surfaces, in words.** Every internal recalculation line carries
     *  it, because the field question is not "was the card open" (the old line said `la carta no
     *  estaba abierta` in all three cases that do not hide, so the rider could not tell a planning
     *  probe that left the card open from a ride with no card at all, and that is the measurement
     *  B1 needs: does the `Calcular` sweep leave the SDK guiding?). */
    fun stateOf(guiding: Boolean, cardOpen: Boolean, routesOpen: Boolean): String =
        (if (guiding) "guiando" else "sin guiar") +
            " · carta " + (if (cardOpen) "abierta" else "cerrada") +
            " · bloque " + (if (routesOpen) "abierto" else "cerrado")

    /** The rule is pure: guiding is the only state where the old card can be stale. */
    fun decide(reason: String, guiding: Boolean, cardOpen: Boolean, routesOpen: Boolean): Decision {
        val hide = guiding && (cardOpen || routesOpen)
        val state = stateOf(guiding, cardOpen, routesOpen)
        val why =
            if (hide) {
                "la carta de ruta se oculta, la línea de ruta se renueva con la nueva carretera"
            } else if (!guiding) {
                "la carta no se oculta: la petición no arranca la guía"
            } else {
                "la carta no se oculta: no había carta ni bloque en pantalla"
            }
        return Decision(
            hideCard = hide,
            lineVisible = true,
            publishEnvelope = guiding,
            log = "$reason: $why · $state",
        )
    }
}
