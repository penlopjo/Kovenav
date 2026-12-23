package es.penlopjo.kovenav.mirror

import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.PanelLayers
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.RouteCardRules
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveStroke
import kotlin.math.min

/**
 * The render of **the one route surface of the bike screen**, split from [TftPanelRender]: the
 * route card, drawn in planning **and** guiding, anchored bottom-left of the band. It is an
 * extension function of the overlay: it re-builds its container from the current Flows,
 * registers its ring keys ([PanelRing.ringSpec]) and its page window ([PanelRing.sectionViewport]),
 * and the presses go through [TftUiOps] with the phone's keys, exactly as before the split.
 */

    // --------------------------------------------------------- the route card
    /** **The one route surface of the bike screen**, drawn in planning **and** guiding, anchored
     *  bottom-left of the band (see `TftPanelOverlay` layout), with the same keys the phone card
     *  registers (`card/calc`, `card/variants`, `card/alt::<n>`, `card-start`, `card-clear`). The `routes` panel
     *  of the panel is gone: `🛣` opens the routes rows inside this card, in both modes. `Calcular`
     *  is in the head row, so the tile does not change the route actions; the chips row of paradas
     *  lives outside (the pill is its door).
     */
    internal fun TftPanelOverlay.renderRouteCard(p: PanelSkin.Pal, availW: Int) {
        ring.beginSection(PanelLayers.CARD)
        val route = KoveRuntime.route.value
        // Visible in **both** modes when the route card rule says so. `Seguir` closes the card
        // (the route is the map); `🛣` opens the routes block, and the card is painted when the rider
        // left it open or the routes block is open. The rule is [RouteCardRules].
        routeCard.visibility = if (KoveState.tftUiMirror.value && RouteCardRules.visible(route.size, KoveState.routeCardOpen.value, KoveState.routesOpen.value)) View.VISIBLE else View.GONE
        if (routeCard.visibility != View.VISIBLE) return
        routeCard.removeAllViews()
        routeCard.paint(p)

        // The routing knobs are not drawn here: `Moto`, `Sin autovías`, `Sin peajes` and the
        // `Alternativas` chip of this head are retired with the route card of the phone. The route
        // type is the one-choice block of the Ajustes form of the phone (see [RouteType]), and the
        // bike screen has no Ajustes form: a ring painted here for a control this screen does not
        // have would be an anillo mentira, and the rows of the routes below **do** carry the type
        // (`usar` / `✓`), so the rider of the bike changes the type by pressing a row.

        // The header names the state: with stops it names the destination, and with the card empty it
        // names the door that fills it. **La carta se pinta vacía**: `RouteCardRules.visible` es la puerta
        // del rider, y una carta escondida deja `🛣` como una teja que abre nada (2026-11-21, `carta-no-abre`).
        routeCard.addView(
            skin.tv(
                if (route.isEmpty()) "la carta está vacía: un destino en la pill"
                else "${route.size} waypoint(s) · destino: ${route.last().primary}",
                KoveSp.BODY, p.ink, bold = true,
            ),
            skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dp(KoveSpace.SM.toInt()) },
        )

        // `Seguir` + `Vaciar`: the action chip in CartoDroid cyan, the second one in
        // plain cyan letters (the phone's `Text` with no background). Las dos letras se pintan
        // suaves cuando la carta no tiene paradas, y **la puerta sigue siendo la misma llave**
        // (`card-start`, `card-clear`): el anillo del rider no cambia con la carta vacía.
        val actions = skin.addRow(routeCard)
        // The key is the phone card's key, and **not** the label: the phone rings `card-start`,
        // so with the label as key the ring never appears on the chip of the bike screen, and
        // the ring the rider had on `Seguir` is lost when the panel takes control (this was
        // the drift `RemoteUiKeys` exists to kill).
        val go = chip("Seguir", false, p, radiusDp = KoveShape.CARD, key = RemoteUiKeys.CARD_START, action = { ops.guide() }).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            background = skin.rounded(KoveShape.CARD, p.accentSoft, KoveStroke.NONE, 0)
            isEnabled = RouteCardRules.startEnabled(route.size)
            setTextColor(if (isEnabled) p.accent else p.soft)
        }
        actions.addView(go, skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val empty = skin.tv("Vaciar", KoveSp.BODY, p.accent).apply {
            setPadding(skin.dp(KoveSpace.SM.toInt()), skin.dp(KoveSpace.SM.toInt()), skin.dp(KoveSpace.SM.toInt()), skin.dp(KoveSpace.SM.toInt()))
            isEnabled = RouteCardRules.clearEnabled(route.size)
            setTextColor(if (isEnabled) p.accent else p.soft)
        }
        ring.ringSpec(RemoteUiKeys.CARD_CLEAR, "Vaciar ruta", empty, { ops.clearRoute() })
        val emptyLp = skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        emptyLp.marginStart = skin.dp(KoveSpace.GAP.toInt())
        actions.addView(empty, emptyLp)
        // `Calcular` es un head de la carta, no una fila tras `🛣`: la carta lo pinta con paradas o sin
        // ellas, y `●` lo puede pulsar con la carta vacía: `RouteOps.calcVariants` escribe el motivo en el
        // log, que es la respuesta la carta no puede dar en dos letras.
        val calc = skin.tv("Calcular", KoveSp.BODY, p.accent).apply {
            setPadding(skin.dp(KoveSpace.SM.toInt()), skin.dp(KoveSpace.SM.toInt()), skin.dp(KoveSpace.SM.toInt()), skin.dp(KoveSpace.SM.toInt()))
        }
        ring.ringSpec(RemoteUiKeys.calc(RemoteUiKeys.PREFIX_CARD), "Calcular rutas", calc, { ops.calcVariants() })
        val calcLp = skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        calcLp.marginStart = skin.dp(KoveSpace.GAP.toInt())
        actions.addView(calc, calcLp)

        // The waypoints in ride order, the last one as the destination (CartoDroid yellow,
        // bold, `🏁`), with the reorder/cancel glyphs the phone row draws. The three glyphs are rung
        // with the place id, so the ring keeps its row when the order changes.
        //
        // The rows are a **page window**: `route.take(6)` left the stops of a long ride out of
        // the ring for good, and a rider guiding cannot open this card (P4 of the TODO list).
        // ▲ on the first row of the window / ▼ on the last moves the window, and the ring keeps
        // the **same glyph** of the row that arrives (`▲` stays `▲`).
        if (route.isNotEmpty()) {
        val wayStart = ring.pageStart(RemoteUiKeys.SECTION_WAYPOINTS, route.size, TftPanelScale.WAY_PAGE)
        skin.addBox(routeCard, wayBox)
        route.slice(wayStart until min(route.size, wayStart + TftPanelScale.WAY_PAGE)).forEachIndexed { i, pt ->
            val n = wayStart + i
            val last = n == route.lastIndex
            val row = skin.addRow(wayBox)
            row.addView(
                skin.tv((if (last) "🏁 " else "· ") + pt.primary, KoveSp.BODY, if (last) p.warn else p.ink, bold = last),
                skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            if (n > 0) {
                val up = ring.glyph(skin.tv("▲", KoveSp.BODY, p.accent), RemoteUiKeys.wayUp(pt.placeId), "▲ ${pt.primary}", { ops.moveWaypoint(pt, -1) })
                row.addView(up, skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = skin.dpf(KoveSpace.XS).toInt(); marginEnd = skin.dpf(KoveSpace.XS).toInt() })
            }
            if (n < route.lastIndex) {
                val down = ring.glyph(skin.tv("▼", KoveSp.BODY, p.accent), RemoteUiKeys.wayDown(pt.placeId), "▼ ${pt.primary}", { ops.moveWaypoint(pt, 1) })
                row.addView(down, skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = skin.dpf(KoveSpace.XS).toInt(); marginEnd = skin.dpf(KoveSpace.XS).toInt() })
            }
            val del = ring.glyph(skin.tv("✕", KoveSp.CARD, p.accent), RemoteUiKeys.wayDel(pt.placeId), "✕ ${pt.primary}", { ops.removeWaypoint(pt) })
            row.addView(del, skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = skin.dp(KoveSpace.SM.toInt()) })
        }
        ring.sectionViewport(
            RemoteUiKeys.SECTION_WAYPOINTS,
            "paradas de la ruta",
            wayBox,
            route.size,
            TftPanelScale.WAY_PAGE,
            vertical = true,
            rowsOf = { RemoteUiKeys.rowsOfWaypoints(route) },
        )
        }

        // The rows of the route: pressing a row is a ring press here with the phone's key
        // (`card/alt::<n>`), so the ring the rider has on the phone card is the ring the rider has on
        // the bike card, and the rows are the SAME list: `RouteFamily.rowsOf` is one row model, so the
        // painted card cannot paint a different route family than the phone paints. `●` is the row the
        // rider touched. `Calcular` is already painted in the head row, so `🛣` opens/closes the rows
        // without moving the head action. `🛣` is the door of this block in **both** modes.
        // **La carta vacía no tiene filas**: el motor no tiene paradas que pedir, y una sección
        // registrada sin filas es una página que el anillo no puede entrar (la misma regla en la
        // carta del teléfono, `PhoneRouteCard`).
        if (KoveState.routesOpen.value && route.isNotEmpty()) {
            val rows = RouteFamily.rowsOf(
                KoveState.legalPathsOnly.value,
                KoveState.routeVariants.value,
                KoveState.osmPlan.value,
                KoveState.selectedRow.value,
            )
            routeCard.addView(
                skin.tv(RouteFamily.labelOf(KoveState.legalPathsOnly.value), KoveSp.META, p.soft),
                skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dp(KoveSpace.SM.toInt()) },
            )
            if (KoveState.variantsBusy.value) {
                routeCard.addView(
                    skin.tv("pidiendo rutas…", KoveSp.META, p.soft),
                    skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dp(KoveSpace.XS.toInt()) },
                )
            }
            val varStart = ring.pageStart(
                RemoteUiKeys.sectionVariants(RemoteUiKeys.PREFIX_CARD),
                rows.size,
                TftPanelScale.VARIANTS_PAGE,
            )
            skin.addBox(routeCard, varBox)
            rows.slice(varStart until min(rows.size, varStart + TftPanelScale.VARIANTS_PAGE)).forEach { r ->
                val row = skin.addRow(varBox)
                // The row is the press: `●` escoge la fila, la misma puerta del teléfono
                // (`RouteOps.pickRow`). La fila **nunca** arranca la guía: `Seguir` es la puerta.
                // Todo T3.3: la puntuación de curvidad viaja con los números de la fila (la misma
                // palabra que pinta la carta del teléfono, `RouteFamily.curvinessSuffix`).
                val score = RouteFamily.curvinessSuffix(r.curviness)
                ring.ringSpec(
                    RemoteUiKeys.altRow(RemoteUiKeys.PREFIX_CARD, r.index),
                    "${r.km} km · ${r.min} min$score · ${r.label}",
                    row,
                    { ops.pickRow(r.index) },
                )
                row.addView(
                    // The two numbers the engine reports, in one line: a route the router refused is
                    // not painted as a row, so `0 km` never appears on the bike screen.
                    skin.tv("${r.km} km · ${r.min} min$score", KoveSp.BODY, p.ink, bold = true),
                    skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                row.addView(
                    skin.tv(if (r.active) "●" else "usar", KoveSp.META, if (r.active) p.ok else p.accent),
                    skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = skin.dp(KoveSpace.SM.toInt()) },
                )
                varBox.addView(
                    skin.tv(r.label, KoveSp.META, p.soft),
                    skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
            }
            ring.sectionViewport(
                RemoteUiKeys.sectionVariants(RemoteUiKeys.PREFIX_CARD),
                "filas de ruta",
                varBox,
                rows.size,
                TftPanelScale.VARIANTS_PAGE,
                vertical = true,
                rowsOf = { RemoteUiKeys.rowsOfAlts(RemoteUiKeys.PREFIX_CARD, rows) },
            )
        }
        // No help line under the rows: `Calcular` paints the routes on the map in full, and the
        // rider reads them there. The sentence under the list was a row the card paid in height, and
        // the bike card has no scroll, so the last row of the list was clipped by the Kove HUD strip.

        // **Radar is not painted in this card.** The bike card painted the census head `Radares del camino (N)`,
        // the census line, the three read-only radar rows, and the `Avisos` chip (phone key `card/avisos`),
        // all of it out of the route surface: flipping the watch adds and removes no route row, and the
        // chip was a **second** ring answering the same `KoveState.radarWatchOn` as the `Radares avisos`
        // switch of the layers card. The painted card is waypoints, `Calcular`, `Seguir`, `Vaciar` and
        // the route-type rows. Radar keeps its own painted surfaces: the `📷` switch of the layers card
        // (`LAYERS_RADAR_WATCH`), the radar card at top-left (`renderRadar`), the `📷` marks of the progress
        // strip and the `Radar` category rows of the chips row. No paradas group, POI row, radar row, help text or
        // chip-row control is injected here.

        routeCard.addView(
            skin.tv("● acciona el anillo · Ver ruta encuadra la ruta en la TFT", KoveSp.META, p.soft),
            skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dp(KoveSpace.SM.toInt()) },
        )
    }
