package es.penlopjo.kovenav.mirror
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.MainActivity
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.ProgressMark
import kotlin.math.min
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.RouteCardRules
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.RouteProgress
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.RouteRoad
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.kove.HandlebarKey
import es.penlopjo.kovenav.kove.HandlebarKeyManager
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.ui.PlacesSearch
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.ui.categoryLabel
import es.penlopjo.kovenav.ui.distanceLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveStroke
import es.penlopjo.kovenav.ui.theme.KoveSize

/**
 * The render of the paginated sections, split from [TftPanelOverlay]: the quick chips,
 * the autocomplete rows, the route card, the radar card, the progress strip and the
 * layers panel. They are extension functions of the overlay: every one re-builds its
 * container from the current Flows, registers its ring keys ([PanelRing.ringSpec]) and
 * its page window ([PanelRing.sectionViewport]), and the presses go through [TftUiOps]
 * with the phone's keys, exactly as before the split.
 */

    // ------------------------------------------------- the quick chips row (`📍`)
    internal fun TftPanelOverlay.renderChips(p: PanelSkin.Pal, night: Boolean, availW: Int) {
        chipsBox.visibility = if (KoveState.poisOpen.value) View.VISIBLE else View.GONE
        if (chipsBox.visibility != View.VISIBLE) return
        chipsBox.removeAllViews()
        val active = KoveState.searchChipQuery.value
        // A chip is a **switch**, and the ring presses it: the row is the door of the search
        // with gloves (the rider cannot type on the bike screen), so the chip is rung and
        // `●` runs the `SearchNearby` of that category on the shared position.
        //
        // The row is drawn as a **page window** (11 chips in 2 rows of 3): the old truncation
        // dropped the chips of the third row, so `Farmacia`, `Parking` and the `✕` que cierra la
        // UI de paradas were never on the bike screen. ▶ at the last chip of the window
        // moves the window, and the chips that arrive are rung. The `✕` is drawn on **every**
        // page: it is the door that closes, and with the phone in the pocket it is the only way
        // to leave the chips.
        val all = PlacesSearch.QUICK_CHIPS
        val start = ring.pageStart(RemoteUiKeys.SECTION_CHIPS, all.size, TftPanelOverlay.CHIPS_PAGE)
        val chips = all.slice(start until min(all.size, start + TftPanelOverlay.CHIPS_PAGE)).map {
            (label, q) ->
            chip(label, active == q, p, night, key = label, action = { ops.chip(label, q) })
        }
        skin.chipFlow(
            chipsBox,
            chips + listOf(chip(RemoteUiKeys.CHIPS_CLOSE, false, p, night, key = RemoteUiKeys.CHIPS_CLOSE, action = { ops.closePois() })),
            availW,
            maxRows = 2,
        )
        ring.sectionViewport(
            RemoteUiKeys.SECTION_CHIPS,
            "chips de paradas",
            chipsBox,
            all.size,
            TftPanelOverlay.CHIPS_PAGE,
            vertical = false,
            rowsOf = { RemoteUiKeys.rowsOfChips(all.map { it.first }) },
        )
    }

    // ------------------------------------------------------ the autocomplete rows
    internal fun TftPanelOverlay.renderResults(p: PanelSkin.Pal) {
        val q = KoveState.searchQuery.value
        val searching = q.isNotEmpty() || KoveState.searchChipQuery.value.isNotEmpty()
        val all = KoveRuntime.searchResults.value
        resultsBox.visibility =
            if (all.isNotEmpty() && (searching || KoveState.poisOpen.value)) View.VISIBLE else View.GONE
        if (resultsBox.visibility != View.VISIBLE) return
        resultsBox.removeAllViews()
        val routeActive = KoveRuntime.route.value.isNotEmpty()
        // The page window is the number of rows the band **really** fits ([pillRowsMax], measured to the
        // physical strip top), not the 4 rows the phone scrolls: a 3rd row at scale 0.7 lands under the
        // bike-data strip, so the rider cannot see it, the ring refuses it, and ▲▼ would page to rows that
        // are not on the screen.
        val rowsMax = pillRowsMax
        val start = ring.pageStart(RemoteUiKeys.SECTION_RESULTS, all.size, rowsMax)
        all.slice(start until min(all.size, start + rowsMax)).forEachIndexed { i, r ->
            val row = skin.rowCard(p, KoveShape.CARD, 12, 10, if (i > 0) 6 else 0)
            // The row is a control of the ring: `▲▼` walk the autocomplete list (only the rows
            // drawn in the strip are in the list), and `●` runs the press the row would get
            // with a thumb. The key is the place id, so the row keeps its ring when the list
            // is re-ordered by a new search.
            ring.ringSpec(RemoteUiKeys.resRow(r.placeId), r.primary, row, { ops.addStop(r) })
            // The place photo square at the left of every row. The
            // photo itself is a billable `FetchPhoto` asked for on an explicit press on
            // the phone, so the panel draws the placeholder square it shows before.
            val photo = skin.tv("📍", KoveSp.TITLE, p.ink).apply {
                gravity = Gravity.CENTER
                background = skin.rounded(KoveShape.ACTION, p.accentSoft, KoveStroke.NONE, 0)
            }
            val photoLp = skin.lin(skin.dpf(KoveSize.PHOTO_WIDE).toInt(), skin.dpf(KoveSize.PHOTO_WIDE).toInt())
            photoLp.marginEnd = skin.dp(KoveSpace.GAP.toInt())
            row.addView(photo, photoLp)

            val col = LinearLayout(context).apply { orientation = skin.VERTICAL }
            val top = skin.addRow(col)
            top.addView(
                skin.tv(r.primary, KoveSp.CARD, p.ink, bold = true),
                skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            val dist = r.distanceLabel()
            if (dist.isNotEmpty()) {
                top.addView(skin.tv(dist, KoveSp.BODY, p.accent, bold = true), skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            val second = skin.addRow(col)
            second.addView(
                skin.tv(r.secondary, KoveSp.BODY, p.soft),
                skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            val cat = r.categoryLabel()
            if (cat.isNotEmpty()) {
                second.addView(skin.tv(cat, KoveSp.BODY, p.accent), skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            row.addView(col, skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            // The two route actions the phone row carries when a route is active: `＋` drops
            // the place **in the route** at its km, `🏁` makes it the destination. The two
            // presses live on the panel too: with the phone asleep, `●` runs them through
            // [TftUiOps], which writes the same route the phone card writes.
            // `＋` is the **stop square in red**, the same tile the phone row paints: red fill
            // (`p.danger`), white sign (`p.onDanger`), 34 dp square, no hairline. The bike screen
            // reads the square through the same design table, so `＋` cannot be cyan on one screen
            // and red on the other.
            if (KoveRuntime.route.value.isNotEmpty()) {
                val plus = ring.glyph(
                    skin.tv("＋", KoveSp.CARD, p.onDanger, bold = true).apply {
                        gravity = Gravity.CENTER
                        background = skin.rounded(KoveShape.ACTION, p.danger, KoveStroke.NONE, 0)
                        val pad = skin.dp(KoveSpace.XS.toInt())
                        setPadding(pad, pad, pad, pad)
                        minWidth = skin.dp(KoveSize.ACTION.toInt())
                        minHeight = skin.dp(KoveSize.ACTION.toInt())
                    },
                    RemoteUiKeys.resAddStop(r.placeId),
                    "＋ ${r.primary}",
                    { ops.addStop(r) },
                )
                val plusLp = skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                plusLp.marginStart = skin.dp(KoveSpace.SM.toInt())
                row.addView(plus, plusLp)
                val flag = ring.glyph(
                    skin.tv("🏁", KoveSp.CARD, p.warn),
                    RemoteUiKeys.resFlag(r.placeId),
                    "🏁 ${r.primary}",
                    { ops.setDestination(r) },
                )
                val flagLp = skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                flagLp.marginStart = skin.dp(KoveSpace.SM.toInt())
                row.addView(flag, flagLp)
            }
            // The `★` glyph is **out** of the panel row: the place card door is the title
            // link on the phone, and on the panel the title is paint with no press, so the
            // panel draws title + `＋ 🏁` and the ring walks those (see `starRung = false`).
            resultsBox.addView(row)
        }
        ring.sectionViewport(
            RemoteUiKeys.SECTION_RESULTS,
            "resultados",
            resultsBox,
            all.size,
            TftPanelOverlay.RESULTS_PAGE,
            vertical = true,
            // The panel rows have no title link (paint), so `▲▼` walk `resRow` + `＋` + `🏁`;
            // on the phone the title carries `resCard` and the walk is one key longer.
            rowsOf = { RemoteUiKeys.rowsOfResults(all, routeActive, starRung = false) },
        )
        if (KoveRuntime.route.value.isNotEmpty()) {
            resultsBox.addView(
                skin.tv("＋ lo pone en el km · 🏁 como destino · se pulsan con ● en la TFT", KoveSp.META, p.soft),
                skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dp(KoveSpace.XS.toInt()) },
            )
        }
    }

    // --------------------------------------------------------- the route card
    /** **The one route surface of the bike screen**, drawn in planning **and** guiding, anchored
     *  bottom-left of the band (see `TftPanelOverlay` layout), with the same keys the phone card
     *  registers (`card/calc`, `card/variants`, `card/alt::<n>`, `card-start`, `card-clear`). The `routes` panel
     *  of the panel is gone: `🛣` opens the routes rows inside this card, in both modes. `Calcular`
     *  is in the head row, so the tile does not change the route actions; `📍` POI UI lives outside.
     */
    internal fun TftPanelOverlay.renderRouteCard(p: PanelSkin.Pal, night: Boolean, availW: Int) {
        val route = KoveRuntime.route.value
        // Visible in **both** modes when the route card rule says so. `Seguir` closes the card
        // (the route is the map); `🛣` opens the routes block, and the card is painted when the rider
        // left it open or the routes block is open. The rule is [RouteCardRules].
        routeCard.visibility = if (RouteCardRules.visible(route.size, KoveState.routeCardOpen.value, KoveState.routesOpen.value)) View.VISIBLE else View.GONE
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
        val go = chip("Seguir", false, p, night, radiusDp = KoveShape.CARD, key = RemoteUiKeys.CARD_START, action = { ops.guide() }).apply {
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
        val wayStart = ring.pageStart(RemoteUiKeys.SECTION_WAYPOINTS, route.size, TftPanelOverlay.WAY_PAGE)
        skin.addBox(routeCard, wayBox)
        route.slice(wayStart until min(route.size, wayStart + TftPanelOverlay.WAY_PAGE)).forEachIndexed { i, pt ->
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
            TftPanelOverlay.WAY_PAGE,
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
                TftPanelOverlay.VARIANTS_PAGE,
            )
            skin.addBox(routeCard, varBox)
            rows.slice(varStart until min(rows.size, varStart + TftPanelOverlay.VARIANTS_PAGE)).forEach { r ->
                val row = skin.addRow(varBox)
                // The row is the press: `●` escoge la fila, la misma puerta del teléfono
                // (`RouteOps.pickRow`). La fila **nunca** arranca la guía: `Seguir` es la puerta.
                ring.ringSpec(
                    RemoteUiKeys.altRow(RemoteUiKeys.PREFIX_CARD, r.index),
                    "${r.km} km · ${r.min} min · ${r.label}",
                    row,
                    { ops.pickRow(r.index) },
                )
                row.addView(
                    // The two numbers the engine reports, in one line: a route the router refused is
                    // not painted as a row, so `0 km` never appears on the bike screen.
                    skin.tv("${r.km} km · ${r.min} min", KoveSp.BODY, p.ink, bold = true),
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
                TftPanelOverlay.VARIANTS_PAGE,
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
        // strip and the `Radar` category rows of `📍`. No paradas group, POI row, radar row, help text or
        // `📍` control is injected here.

        routeCard.addView(
            skin.tv("● acciona el anillo · Ver ruta encuadra la ruta en la TFT", KoveSp.META, p.soft),
            skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dp(KoveSpace.SM.toInt()) },
        )
    }

    // --------------------------------------------------------- the radar card
    /** The top-left radar card. [uiMirrored] is `UI en TFT`: with the mirror off the phone's cards
     *  are not drawn on the bike screen, so the card is GONE and its (read-only) rows are not on
     *  the screen. The tiles and the panels of the top slot are **not** gated by it. */
    internal fun TftPanelOverlay.renderRadar(p: PanelSkin.Pal, uiMirrored: Boolean) {
        val ahead = KoveState.radarAhead.value
        val show = uiMirrored && KoveState.radarWatchOn.value && ahead != null
        radarCard.visibility = if (show) View.VISIBLE else View.GONE
        if (ahead == null) return
        val meters = if (ahead.meters < 950) "${ahead.meters} m" else "%.1f km".format(ahead.meters / 1000.0)
        radarCard.paint(p, p.warn)
        radarCircle.text = ahead.limitKmh?.toString() ?: "📷"
        // The letters of a filled yellow sign are CartoDroid's dark brown: white on `#FFFF00` is
        // 1.7:1, so a 30 km/h limit painted in white is not a limit the rider reads.
        radarCircle.setTextColor(p.onWarn)
        radarCircle.background = skin.rounded(21f, p.warn, KoveStroke.NONE, 0)
        radarTitle.text = "Radar · $meters"
        radarTitle.setTextColor(p.ink)
        radarLabel.text = ahead.label
        radarLabel.setTextColor(p.soft)
        radarLabel.visibility = if (ahead.label.isNotBlank()) View.VISIBLE else View.GONE
        radarMode.text = if (KoveState.navRunning.value) "aviso activo" else "lista de la ruta"
        radarMode.setTextColor(p.warn)
    }

    // ------------------------------------------------------- the progress strip
    /** The progress strip, in the same stack as the radar card. [uiMirrored] is `UI en TFT`: with
     *  the mirror off the stack is closed, so the strip is not drawn and not in the ring. */
    internal fun TftPanelOverlay.renderBar(p: PanelSkin.Pal, uiMirrored: Boolean) {
        val route = KoveRuntime.route.value
        val coords = RouteStore.coords.value
        val pts = route.mapNotNull { pt -> coords[pt.placeId] }
        val marks = RouteProgress.marks(route, coords, KoveRuntime.roadPois.value, KoveRuntime.radars.value)
        val pos = KoveState.position.value
        // la carretera es la del SDK, y el par `(kmNow, totalKm)` es el mismo que la línea: el road km del
        // SDK sólo con la guía puesta (el Tbt viejo no manda)
        val road = RouteRoad.of(pts, KoveState.routeEnvelope.value)
        val guiding = KoveState.navRunning.value
        val barPair = RouteLine.progress(road, guiding, KoveState.tbt.value.totalMeters,
            KoveState.tbt.value.remainingMeters, pos?.latitude, pos?.longitude)
        val total = barPair.second
        val km = barPair.first
        val show = uiMirrored && guiding && total > 0.0 && marks.isNotEmpty()
        barCard.visibility = if (show) View.VISIBLE else View.GONE
        radarStack.visibility =
            if (uiMirrored && (radarCard.visibility == View.VISIBLE || barCard.visibility == View.VISIBLE)) View.VISIBLE else View.GONE
        if (!show) return
        barCard.paint(p, p.accent)
        barTitle.text =
            if (km != null) "${"%.1f".format(km)} km de ${"%.1f".format(total)}"
            else "${"%.1f".format(total)} km de ruta"
        barTitle.setTextColor(p.ink)
        barView.marks = marks
        barView.totalKm = total
        barView.kmNow = km
        barView.pal = p
        barView.invalidate()
        barCounts.text = "${marks.count { it.kind == RouteProgress.WP }} paradas · " +
            "${marks.count { it.kind == RouteProgress.GAS }} ⛽ · " +
            "${marks.count { it.kind == RouteProgress.RADAR }} 📷"
        barCounts.setTextColor(p.soft)
    }

    /**
     * La **línea de la izquierda** en la TFT: la misma carta, la misma [RouteLine] y el mismo color
     * semántico que `ui/PhoneRouteLine.kt`. La barra de progreso de arriba **sigue siendo la barra**: la
     * línea es la carretera pintada a la izquierda, llena del origen al rider, con la marca de cada POI y
     * las letras de lo que **queda** hasta él (`⛽ 2,4 km Reppsa`, `📷 950 m 50`).
     *
     * **Read-only**: la carta no registra clave, no hay `●` que la pulse. La puerta del aviso de radar
     * (1 Hz, voz + biiiz) sigue siendo `📷` de las capas (`LAYERS_RADAR_WATCH`), y el `📷` de la línea es
     * el signo de la categoría encendida, no una puerta.
     *
     * El **rail** es el hueco de la TFT: `railHdp` medido en px de la pantalla de la Kove, y el `lay` se
     * hace **en esas px**, con `rowHpx` de `KoveSize.BAR_ROW`: `RouteLine.MAX_PANEL_MARKS` (5) filas caben,
     * las que no caben se dejan (el panel no tiene scroll). La línea se loga con las filas que se pintan y
     * el rail en px, porque la carta cuelga del `radarStack` y el strip visible son 512 px: la lectura del
     * campo (`tools/tft-bank.ps1`) es con la carta de radar pintada y la barra de progreso debajo.
     */
    internal fun TftPanelOverlay.renderLine(p: PanelSkin.Pal, uiMirrored: Boolean) {
        val route = KoveRuntime.route.value
        val coords = RouteStore.coords.value
        val pts = route.mapNotNull { pt -> coords[pt.placeId] }
        val pos = KoveState.position.value
        // el mismo par `(kmNow, totalKm)` que la barra, sobre la misma carretera
        val road = RouteRoad.of(pts, KoveState.routeEnvelope.value)
        val linePair = RouteLine.progress(road, KoveState.navRunning.value, KoveState.tbt.value.totalMeters,
            KoveState.tbt.value.remainingMeters, pos?.latitude, pos?.longitude)
        val total = linePair.second
        val km = linePair.first
        val kinds = KoveRuntime.roadPoiCats.value
        val marks = RouteLine.marks(
            route, coords, KoveRuntime.roadPois.value, KoveRuntime.radars.value, kinds, km, total, road,
        ).take(RouteLine.MAX_PANEL_MARKS)
        lineCard.visibility = if (uiMirrored && total > 0.0 && marks.isNotEmpty()) View.VISIBLE else View.GONE
        // el stack del top-left: la carta de radar, la barra de progreso y la línea, la misma regla de
        // visibilidad que `renderBar` calcula, con la carta de la línea añadida
        radarStack.visibility = if (uiMirrored && (radarCard.visibility == View.VISIBLE ||
            barCard.visibility == View.VISIBLE || lineCard.visibility == View.VISIBLE)
        ) View.VISIBLE else View.GONE
        if (lineCard.visibility != View.VISIBLE) return
        lineCard.paint(p, p.accent)
        lineTitle.text =
            if (km != null) "${"%.1f".format(km)} km de ${"%.1f".format(total)}"
            else "${"%.1f".format(total)} km de ruta"
        lineTitle.setTextColor(p.ink)
        val railHpx = skin.dp(railHdp.toInt())
        val rowHpx = skin.dp(KoveSize.BAR_ROW.toInt())
        val placed = RouteLine.lay(marks, total, railHpx, rowHpx)
        lineView.placed = placed
        lineView.totalKm = total
        lineView.kmNow = km
        lineView.pal = p
        lineView.invalidate()
        lineLabels.removeAllViews()
        for (pl in placed) {
            // el mismo color semántico que el móvil: radar y destino son atención (amarillo CRTDRD), la
            // parada es la tinta de la ruta, el POI del corredor es acción (cian CRTDRD)
            val ink = when (pl.mark.kind) {
                RouteLine.DEST, "radar" -> p.warn
                RouteLine.WP -> p.ink
                else -> p.accent
            }
            val tv = skin.tv(
                RouteLine.tag(pl.mark),
                KoveSp.META,
                ink,
            )
            val lp = skin.fl(ViewGroup.LayoutParams.WRAP_CONTENT, rowHpx, Gravity.TOP)
            lp.topMargin = pl.y
            lineLabels.addView(tv, lp)
        }
        lineCounts.text = RouteLine.counts(marks) +
            " · ≤ ${"%.1f".format(RouteLine.MAX_OFF_KM)} km de la carretera"
        lineCounts.setTextColor(p.soft)
        val rows = placed.size
        if (rows != lastLineRows) {
            lastLineRows = rows
            KoveLog.add(
                "pintado",
                "línea TFT: $rows fila(s) en ${railHpx}px de rail · ${RouteLine.kindsLabel(kinds)}",
            )
        }
    }

    // ---------------------------------------------------------- the layers panel
    internal fun TftPanelOverlay.renderLayers(p: PanelSkin.Pal, night: Boolean, availW: Int) {
        layersCard.visibility = if (KoveState.layersOpen.value) View.VISIBLE else View.GONE
        if (layersCard.visibility != View.VISIBLE) return
        layersCard.removeAllViews()
        layersCard.paint(p)
        val box = LinearLayout(context).apply { orientation = skin.VERTICAL }
        layersCard.addView(box, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        skin.chipFlow(
            box,
            listOf(
                // Every chip is a control of the ring, with the key the phone control carries
                // (the phone's four switches are 44 dp glyph tiles, so `Tráfico` carries the
                // key `🚗`, `Voz` the key `🔊`, `Noche` `🌙` and the radar watch `📷`), and the
                // press is the state write of [TftUiOps] with the phone's prefs key, so the
                // phone shows the same chip ticked when it wakes.
                chip(RemoteUiKeys.CHIP_MAP, KoveState.mapType.value == GoogleMap.MAP_TYPE_NORMAL, p, night, action = { ops.mapType(GoogleMap.MAP_TYPE_NORMAL, "Mapa") }),
                chip(RemoteUiKeys.CHIP_TERRAIN, KoveState.mapType.value == GoogleMap.MAP_TYPE_TERRAIN, p, night, action = { ops.mapType(GoogleMap.MAP_TYPE_TERRAIN, "Relieve") }),
                chip(RemoteUiKeys.CHIP_SATELLITE, KoveState.mapType.value == GoogleMap.MAP_TYPE_SATELLITE, p, night, action = { ops.mapType(GoogleMap.MAP_TYPE_SATELLITE, "Foto") }),
                chip(RemoteUiKeys.CHIP_HYBRID, KoveState.mapType.value == GoogleMap.MAP_TYPE_HYBRID, p, night, action = { ops.mapType(GoogleMap.MAP_TYPE_HYBRID, "Híbrida") }),
                chip("Tráfico", KoveState.trafficEnabled.value, p, night, key = RemoteUiKeys.LAYERS_TRAFFIC, action = { ops.traffic(!KoveState.trafficEnabled.value) }),
                chip("Voz", KoveState.voiceGuidance.value, p, night, key = RemoteUiKeys.LAYERS_VOICE, action = { ops.voice(!KoveState.voiceGuidance.value) }),
                chip("Noche", night, p, night, key = RemoteUiKeys.LAYERS_NIGHT, action = { ops.night(!night) }),
                chip("Radares avisos", KoveState.radarWatchOn.value, p, night, key = RemoteUiKeys.LAYERS_RADAR_WATCH, action = { ops.radarWatch(!KoveState.radarWatchOn.value) }),
                chip(RemoteUiKeys.CHIP_MIRROR, KoveState.mirrorOn.value, p, night, action = { ops.mirrorCam(!KoveState.mirrorOn.value) }),
                chip(RemoteUiKeys.CHIP_UI_IN_TFT, KoveState.tftUiMirror.value, p, night, action = { ops.tftUi(!KoveState.tftUiMirror.value) }),
            ),
            // The chips wrap at the **card's inner width** ([cardInner] of `renderAll`), not at the
            // width of the panel: the card is the surface the rider reads, and a row that wraps at a
            // wider number hangs outside its border.
            availW,
            maxRows = 4,
        )
        // `Ver ruta` frames the route on the **panel** map: the phone card is planning-only, so
        // the chip is drawn here when the rider is planning, and `●` frames the panel camera
        // (the phone frames its own map when it is awake).
        if (!KoveState.navRunning.value) {
            box.addView(
                chip(RemoteUiKeys.CHIP_OVERVIEW, false, p, night, action = { ops.overview() }),
                skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dp(KoveSpace.SM.toInt()) },
            )
        }
        // The line of who drives the camera is not painted here, as it is not painted in the phone
        // panel: the two mirror chips above say what travels to the TFT, which is the switch the
        // rider of the bike uses, and the sentence is diagnosis, so it lives in the log
        // (`CameraMirror.ownerLine()` is written by `MirrorService` with the mirror state).
        // The state of the radar census and its refresh button are **not** here either: the phone
        // moved them to the Ajustes form (the panel de capas is the switchboard of the map, and
        // the census is a dataset that never appears painted on it), and this screen has no Ajustes
        // form. The key lives only in the menu, so a ring painted in this card for a control this
        // screen does not have would be an anillo mentira for the rider of the bike.
    }

