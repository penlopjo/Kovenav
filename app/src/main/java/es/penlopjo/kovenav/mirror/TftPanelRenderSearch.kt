package es.penlopjo.kovenav.mirror

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.PanelLayers
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.ui.PlacesSearch
import es.penlopjo.kovenav.ui.categoryLabel
import es.penlopjo.kovenav.ui.distanceLabel
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveStroke
import es.penlopjo.kovenav.ui.theme.KoveSize
import kotlin.math.min

/**
 * The render of the search surface on the bike screen, split from [TftPanelRender]: the quick
 * chips row (the pill opens it) and the autocomplete rows. They are extension functions of the
 * overlay: every one re-builds its container from the current Flows, registers its ring keys
 * ([PanelRing.ringSpec]) and its page window ([PanelRing.sectionViewport]), and the presses go
 * through [TftUiOps] with the phone's keys, exactly as before the split.
 */

    // ------------------------------------------------- the quick chips row (the pill opens it)
    internal fun TftPanelOverlay.renderChips(p: PanelSkin.Pal, availW: Int) {
        ring.beginSection(PanelLayers.CHIPS)
        // The gate is the shared state of [SearchRules]: the row is drawn only with an **empty** card,
        // exactly as the phone pill. With a loaded route the container is GONE, so its chip keys are not
        // in the ring (see [PanelRing.visibleInOverlay]) and `▲▼` never lands on a chip the rider cannot
        // see.
        chipsBox.visibility =
            if (KoveState.poisOpen.value && KoveState.searchSurfaceAllowed()) View.VISIBLE else View.GONE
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
        val start = ring.pageStart(RemoteUiKeys.SECTION_CHIPS, all.size, TftPanelScale.CHIPS_PAGE)
        val chips = all.slice(start until min(all.size, start + TftPanelScale.CHIPS_PAGE)).map {
            (label, q) ->
            chip(label, active == q, p, key = label, action = { ops.chip(label, q) })
        }
        skin.chipFlow(
            chipsBox,
            chips + listOf(chip(RemoteUiKeys.CHIPS_CLOSE, false, p, key = RemoteUiKeys.CHIPS_CLOSE, action = { ops.closePois() })),
            availW,
            maxRows = 2,
        )
        ring.sectionViewport(
            RemoteUiKeys.SECTION_CHIPS,
            "chips de paradas",
            chipsBox,
            all.size,
            TftPanelScale.CHIPS_PAGE,
            vertical = false,
            rowsOf = { RemoteUiKeys.rowsOfChips(all.map { it.first }) },
        )
    }

    // ------------------------------------------------------ the autocomplete rows
    internal fun TftPanelOverlay.renderResults(p: PanelSkin.Pal) {
        ring.beginSection(PanelLayers.RESULTS)
        val q = KoveState.searchQuery.value
        val searching = q.isNotEmpty() || KoveState.searchChipQuery.value.isNotEmpty()
        val all = KoveRuntime.searchResults.value
        resultsBox.visibility =
            if (all.isNotEmpty() && (searching || KoveState.poisOpen.value) && KoveState.searchSurfaceAllowed())
                View.VISIBLE
            else
                View.GONE
        if (resultsBox.visibility != View.VISIBLE) return
        resultsBox.removeAllViews()
        // The page window is the number of rows the band **really** fits ([pillRowsMax], measured to the
        // physical strip top), not the 4 rows the phone scrolls: a row under the bike-data strip cannot
        // be seen, the ring refuses it, and ▲▼ would page to rows that are not on the screen.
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
            // The `★` glyph is **out** of the panel row: the place card door is the title
            // link on the phone, and on the panel the title is paint with no press, so the
            // panel draws the title and the ring walks it (see `starRung = false`). The two route
            // actions `＋`/`🏁` are **not** painted here: with a route loaded the results surface is
            // not drawn ([SearchRules]), so a row action that inserts a stop in the ride has no row
            // to sit on in any of the two screens.
            resultsBox.addView(row)
        }
        ring.sectionViewport(
            RemoteUiKeys.SECTION_RESULTS,
            "resultados",
            resultsBox,
            all.size,
            rowsMax,
            vertical = true,
            // The panel rows have no title link (paint), so `▲▼` walk `resRow` only; on the phone the
            // title carries `resCard` and the walk is one key longer. The route actions `＋`/`🏁` are out:
            // the results are painted **only with an empty card** ([SearchRules]).
            rowsOf = { RemoteUiKeys.rowsOfResults(all, starRung = false) },
        )
    }
