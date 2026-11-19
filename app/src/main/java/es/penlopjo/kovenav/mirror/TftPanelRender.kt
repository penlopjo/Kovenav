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
import es.penlopjo.kovenav.core.RadarStore
import kotlin.math.min
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.RouteProgress
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RouteVariants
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
    internal fun TftPanelOverlay.renderRouteCard(p: PanelSkin.Pal, night: Boolean, availW: Int) {
        val route = KoveRuntime.route.value
        routeCard.visibility = if (route.isNotEmpty() && !KoveState.navRunning.value) View.VISIBLE else View.GONE
        if (routeCard.visibility != View.VISIBLE) return
        routeCard.removeAllViews()
        routeCard.paint(p)

        // The routing knobs are not drawn here: `Moto`, `Sin autovías`, `Sin peajes` and the
        // `Alternativas` chip of this head are retired with the route card of the phone. The route
        // type is the one-choice block of the Ajustes form of the phone (see [RouteType]), and the
        // bike screen has no Ajustes form: a ring painted here for a control this screen does not
        // have would be an anillo mentira, and the rows of the routes below **do** carry the type
        // (`usar` / `✓`), so the rider of the bike changes the type by pressing a row.

        // The header names the destination, so the rider reads where the route ends
        // without counting rows.
        routeCard.addView(
            skin.tv("${route.size} waypoint(s) · destino: ${route.last().primary}", KoveSp.BODY, p.ink, bold = true),
            skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dp(KoveSpace.SM.toInt()) },
        )

        // `Seguir ruta` + `Vaciar`: the action chip in CartoDroid cyan, the second one in
        // plain cyan letters (the phone's `Text` with no background).
        val actions = skin.addRow(routeCard)
        // The key is the phone card's key, and **not** the label: the phone rings `card-start`,
        // so with the label as key the ring never appears on the chip of the bike screen, and
        // the ring the rider had on `Seguir ruta` is lost when the panel takes control (this was
        // the drift `RemoteUiKeys` exists to kill).
        val go = chip("Seguir ruta", false, p, night, radiusDp = KoveShape.CARD, key = RemoteUiKeys.CARD_START, action = { ops.guide() }).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            background = skin.rounded(KoveShape.CARD, p.accentSoft, KoveStroke.NONE, 0)
            setTextColor(p.accent)
        }
        actions.addView(go, skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val empty = skin.tv("Vaciar", KoveSp.BODY, p.accent).apply { setPadding(skin.dp(KoveSpace.SM.toInt()), skin.dp(KoveSpace.SM.toInt()), skin.dp(KoveSpace.SM.toInt()), skin.dp(KoveSpace.SM.toInt())) }
        ring.ringSpec(RemoteUiKeys.CARD_CLEAR, "Vaciar ruta", empty, { ops.clearRoute() })
        val emptyLp = skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        emptyLp.marginStart = skin.dp(KoveSpace.GAP.toInt())
        actions.addView(empty, emptyLp)

        // The waypoints in ride order, the last one as the destination (CartoDroid yellow,
        // bold, `🏁`), with the reorder/cancel glyphs the phone row draws. The three glyphs are rung
        // with the place id, so the ring keeps its row when the order changes.
        //
        // The rows are a **page window**: `route.take(6)` left the stops of a long ride out of
        // the ring for good, and a rider guiding cannot open this card (P4 of the TODO list).
        // ▲ on the first row of the window / ▼ on the last moves the window, and the ring keeps
        // the **same glyph** of the row that arrives (`▲` stays `▲`).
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

        // The alternatives of the route: `Calcular` and pressing a row are ring presses here
        // too, with the phone's keys (`card/calc`, `card/var::<tipo>`), so the ring the rider
        // has on the phone card is the ring the rider has on the bike card. The `✓` is the
        // route type the app is routing with.
        val variants = KoveState.routeVariants.value
        val activeKey = KoveState.routeType.value.key
        val varHead = skin.addRow(routeCard)
        varHead.addView(
            skin.tv("Rutas por tipo (${variants.size})", KoveSp.META, p.soft),
            skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        val calc = skin.tv("Calcular", KoveSp.BODY, p.accent)
        ring.ringSpec(RemoteUiKeys.calc(RemoteUiKeys.PREFIX_CARD), "Calcular rutas", calc, { ops.calcVariants() })
        val calcLp = skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        calcLp.marginStart = skin.dp(KoveSpace.GAP.toInt())
        varHead.addView(calc, calcLp)
        if (KoveState.variantsBusy.value) {
            routeCard.addView(
                skin.tv("pidiendo rutas al SDK…", KoveSp.META, p.soft),
                skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dp(KoveSpace.XS.toInt()) },
            )
        }
        val varStart = ring.pageStart(
            RemoteUiKeys.sectionVariants(RemoteUiKeys.PREFIX_CARD),
            variants.size,
            TftPanelOverlay.VARIANTS_PAGE,
        )
        skin.addBox(routeCard, varBox)
        variants.slice(varStart until min(variants.size, varStart + TftPanelOverlay.VARIANTS_PAGE)).forEach { v ->
            val active = v.key == activeKey
            val row = skin.addRow(varBox)
            // The row is the press: `●` sets the route type to that variant and paints its route on
            // the map, the same press the phone row has. On the bike screen this row IS the
            // route-type control: there is no Ajustes form here, and the rider of the bike changes
            // the type by pressing a type. The row never starts guidance: `Seguir ruta` is the door.
            ring.ringSpec(
                RemoteUiKeys.variant(RemoteUiKeys.PREFIX_CARD, v.key),
                if (v.ok) "${RouteVariants.kmOf(v.meters)} ${v.type.label}" else v.status,
                row,
                { ops.pickVariant(v) },
            )
            row.addView(
                // A route the SDK refused is named by its status, not as 0 km.
                skin.tv(
                    if (v.ok) "${RouteVariants.kmOf(v.meters)} · ${RouteVariants.minOf(v.seconds)}" else v.status,
                    12f,
                    p.ink,
                    bold = true,
                ),
                skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            row.addView(
                skin.tv(if (active) "✓" else if (v.ok) "usar" else "—", KoveSp.META, if (active) p.ok else p.accent),
                skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = skin.dp(KoveSpace.SM.toInt()) },
            )
            varBox.addView(
                skin.tv(v.type.label, KoveSp.META, p.soft),
                skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }
        ring.sectionViewport(
            RemoteUiKeys.sectionVariants(RemoteUiKeys.PREFIX_CARD),
            "rutas alternativas",
            varBox,
            variants.size,
            TftPanelOverlay.VARIANTS_PAGE,
            vertical = true,
            rowsOf = { RemoteUiKeys.rowsOfVariants(RemoteUiKeys.PREFIX_CARD, variants) },
        )
        // No help line under the rows: `Calcular` paints the routes on the map in full, and the
        // rider reads them there. The sentence under the list was a row the card paid in height, and
        // the bike card has no scroll, so the last row of the list was clipped by the Kove HUD strip.

        // The POI section is the `📍` list of the card: one button opens it on the phone,
        // and the panel draws it when the phone has it open.
        if (KoveState.poisOpen.value) {
            routeCard.addView(skin.tv("POIs del camino", KoveSp.META, p.soft), skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dp(KoveSpace.SM.toInt()) })
            val ticked = KoveRuntime.roadPoiCats.value
            val catsAll = RoadPois.CATS
            val catStart = ring.pageStart(RemoteUiKeys.SECTION_POI_CATS, catsAll.size, TftPanelOverlay.CATS_PAGE)
            skin.addBox(routeCard, poiCatsBox)
            skin.chipFlow(
                poiCatsBox,
                catsAll.slice(catStart until min(catsAll.size, catStart + TftPanelOverlay.CATS_PAGE)).map {
                    // The key is the phone chip's key: the phone card writes `Radar (lista)`
                    // for the census category, and the panel keeps the short label (the panel
                    // rows drop the chips that do not fit, so a longer word can make
                    // `Parking`/`Radar` vanish).
                    chip(
                        it.label,
                        ticked.contains(it.key),
                        p,
                        night,
                        key = RemoteUiKeys.catKey(it.label),
                        action = { ops.poiCat(it.key) },
                    )
                },
                availW - skin.dpf(KoveSize.PANEL_INSET).toInt(),
                maxRows = 2,
            )
            ring.sectionViewport(
                RemoteUiKeys.SECTION_POI_CATS,
                "categorias de paradas",
                poiCatsBox,
                catsAll.size,
                TftPanelOverlay.CATS_PAGE,
                vertical = false,
                rowsOf = { RemoteUiKeys.rowsOfCats(catsAll.map { it.label }) },
            )
            val poisAll = KoveRuntime.roadPois.value
            val poiStart = ring.pageStart(RemoteUiKeys.SECTION_POIS, poisAll.size, TftPanelOverlay.POIS_PAGE)
            skin.addBox(routeCard, poiBox)
            poisAll.slice(poiStart until min(poisAll.size, poiStart + TftPanelOverlay.POIS_PAGE)).forEach { poi ->
                val row = skin.addRow(poiBox)
                row.addView(
                    skin.tv(
                        "${poi.icon} ${poi.name} · ${RoadPois.distLabel(poi.distRiderM)} a mí · km ${"%.1f".format(poi.kmAlong)}",
                        12f,
                        p.ink,
                    ),
                    skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                val plus = ring.glyph(skin.tv("＋", KoveSp.CARD, p.accent), RemoteUiKeys.poiRow(poi.placeId), "＋ ${poi.name}", { ops.addPoi(poi) })
                row.addView(plus, skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = skin.dp(KoveSpace.SM.toInt()) })
            }
            ring.sectionViewport(
                RemoteUiKeys.SECTION_POIS,
                "POIs del camino",
                poiBox,
                poisAll.size,
                TftPanelOverlay.POIS_PAGE,
                vertical = true,
                rowsOf = { RemoteUiKeys.rowsOfPois(poisAll) },
            )

            // The radars of the corridor: the OSM census, read-only, with the `mira ✔` /
            // `sentido contrario` note that says why each one is (or is not) announced.
            val radars = KoveRuntime.radars.value
            val radarHead = skin.addRow(routeCard)
            radarHead.addView(
                skin.tv("Radares del camino (${radars.size})", KoveSp.META, p.soft),
                skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            radarHead.addView(
                // The key is the phone card's key (`card/avisos`), so the ring the rider has on
                // the phone card is the ring the rider has on the bike card.
                chip(RemoteUiKeys.CHIP_AVISOS, KoveState.radarWatchOn.value, p, night, key = RemoteUiKeys.CARD_AVISOS, action = { ops.radarWatch(!KoveState.radarWatchOn.value) }),
                skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            // The caption that tells the two radar words apart on the phone, drawn on the
            // panel too: `Radar (lista)` in the category chips is the census list, `Avisos`
            // is the 1 Hz watch (tarjeta a 1 km, voz a 500 m, vibración a 200 m).
            routeCard.addView(
                skin.tv("avisos 1 km / 500 m / 200 m · ${if (KoveState.radarWatchOn.value) "ON" else "OFF"}", KoveSp.META, p.soft),
                skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dp(KoveSpace.XS.toInt()) },
            )
            routeCard.addView(skin.tv(RadarStore.census.value, KoveSp.META, p.soft), skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dp(KoveSpace.XS.toInt()) })
            // The radar rows are **read-only**: they draw no key, so the ring is never inside
            // this section, and a page window here cannot be moved with ▲▼ (the door that
            // reaches the rest of the list is P4 of the TODO list). The truncation stays, and
            // the head names the total, so the rider knows the list is longer than the rows drawn.
            radars.take(3).forEach { r ->
                val row = skin.addRow(routeCard)
                row.addView(
                    skin.tv("📷 ${r.radar.limitKmh?.toString() ?: "—"} · ${"%.1f".format(r.kmAlong)} km", KoveSp.BODY, p.ink),
                    skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                row.addView(
                    skin.tv(if (r.facing) "mira ✔" else "sentido contrario", KoveSp.META, if (r.facing) p.ok else p.warn),
                    skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
            }
        }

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
        val total = RouteProgress.totalKm(coords, route)
        val pos = KoveState.position.value
        val km = pos?.let { RouteProgress.kmAt(pts, it.latitude, it.longitude) }
        val show = uiMirrored && KoveState.navRunning.value && total > 0.0 && marks.isNotEmpty()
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

    // ---------------------------------------------------------- the routes panel (`🛣`)
    /**
     * The routes panel of the phone (`🛣`) drawn in the panel window: the head, `Calcular`,
     * `Alternativas` and the rows of the routes the SDK computed for the same stops.
     *
     * It is a **card of its own** (`routesCard`), in the same bottom-end anchor the layers card
     * takes: the phone has one top-right slot for the three panels, and the panel window takes
     * the same rule (see [KoveState]), so only one card is visible at a time.
     *
     * The rows are the rows of the phone's routes panel, so their keys carry the `routes` prefix
     * the phone carries, not the `card` prefix of the route card. The two sections can be drawn on
     * the same screen at the same time (planning: the card is open, the panel is open), and two
     * rows with one key are the ring pressing a row the rider is not looking at (see the `id`
     * parameter of the phone's `MapChip`).
     *
     * It is openable **while guiding**: the route card is hidden guiding (the phone hides it too),
     * so on the bike screen this is the only door to the routes of a ride that has started.
     */
    internal fun TftPanelOverlay.renderRoutes(p: PanelSkin.Pal, night: Boolean, availW: Int) {
        routesCard.visibility = if (KoveState.routesOpen.value) View.VISIBLE else View.GONE
        if (routesCard.visibility != View.VISIBLE) return
        routesCard.removeAllViews()
        routesCard.paint(p)
        val box = LinearLayout(context).apply { orientation = skin.VERTICAL }
        routesCard.addView(box, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // The head names the door in words: the tile is a glyph, and the rider who opens it with
        // the ring reads the line.
        box.addView(
            skin.tv("Rutas de estos stops", KoveSp.BODY, p.accent, bold = true),
            skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        val variants = KoveState.routeVariants.value
        val activeKey = KoveState.routeType.value.key
        val head = skin.addRow(box)
        head.addView(
            skin.tv("Rutas por tipo (${variants.size})", KoveSp.META, p.soft),
            skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        val calc = skin.tv("Calcular", KoveSp.BODY, p.accent)
        ring.ringSpec(RemoteUiKeys.calc(RemoteUiKeys.PREFIX_ROUTES), "Calcular rutas", calc, { ops.calcVariants() })
        val calcLp = skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        calcLp.marginStart = skin.dp(KoveSpace.GAP.toInt())
        head.addView(calc, calcLp)
        if (KoveState.variantsBusy.value) {
            box.addView(
                skin.tv("pidiendo rutas al SDK…", KoveSp.META, p.soft),
                skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dp(KoveSpace.XS.toInt()) },
            )
        }
        if (variants.isNotEmpty()) {
            val varStart = ring.pageStart(
                RemoteUiKeys.sectionVariants(RemoteUiKeys.PREFIX_ROUTES),
                variants.size,
                TftPanelOverlay.VARIANTS_PAGE,
            )
            skin.addBox(box, routesBox)
            variants.slice(varStart until min(variants.size, varStart + TftPanelOverlay.VARIANTS_PAGE)).forEach { v ->
                val active = v.key == activeKey
                val row = skin.addRow(routesBox)
                // `●` sets the route type to that variant and paints its route on the map, the same
                // press the phone row has — and on the bike screen this row is the route-type control
                // itself (no Ajustes form here). The row never starts guidance: `Seguir ruta`
                // (`card-start`) is the door that starts the selected route.
                ring.ringSpec(
                    RemoteUiKeys.variant(RemoteUiKeys.PREFIX_ROUTES, v.key),
                    if (v.ok) "${RouteVariants.kmOf(v.meters)} ${v.type.label}" else v.status,
                    row,
                    { ops.pickVariant(v) },
                )
                row.addView(
                    skin.tv(
                        if (v.ok) "${RouteVariants.kmOf(v.meters)} · ${RouteVariants.minOf(v.seconds)}" else v.status,
                        12f,
                        p.ink,
                        bold = true,
                    ),
                    skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                row.addView(
                    skin.tv(if (active) "✓" else if (v.ok) "usar" else "—", KoveSp.META, if (active) p.ok else p.accent),
                    skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = skin.dp(KoveSpace.SM.toInt()) },
                )
                routesBox.addView(
                    skin.tv(v.type.label, KoveSp.META, p.soft),
                    skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
            }
            ring.sectionViewport(
                RemoteUiKeys.sectionVariants(RemoteUiKeys.PREFIX_ROUTES),
                "rutas alternativas",
                routesBox,
                variants.size,
                TftPanelOverlay.VARIANTS_PAGE,
                vertical = true,
                rowsOf = { RemoteUiKeys.rowsOfVariants(RemoteUiKeys.PREFIX_ROUTES, variants) },
            )
            // No help line under the rows (the same rule the phone panel and the card of the bike
            // have): the sweep paints the routes on the map in full, and the rider of the bike
            // presses `Seguir ruta` (`card-start`) to run the selected one.
        }
    }
