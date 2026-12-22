package es.penlopjo.kovenav.mirror

import android.view.View
import androidx.core.view.isVisible
import android.view.Gravity
import android.util.TypedValue
import android.widget.TextView
import android.widget.LinearLayout
import es.penlopjo.kovenav.core.PanelLayers
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveStroke

/** The phone's square map tile, registered with the same remote key. */
internal fun TftPanelOverlay.tile(glyph: String, key: String, label: String, action: () -> Unit): TextView =
    TextView(context).apply {
        text = glyph
        setTextSize(TypedValue.COMPLEX_UNIT_SP, KoveSize.TILE * KoveSize.GLYPH * skin.scale)
        gravity = Gravity.CENTER
        ring.ringSpec(key, label, this, action, static = true)
    }

/**
 * **La columna de tejas de la panel pintada, repintada por superficie.** Sale de `TftPanelOverlay.kt`
 * por la regla dura 9 de AGENTS.md: la columna es la superficie que el anillo camina con el teléfono
 * dormido, y la lectura de campo (la y que ocupa la columna frente al strip de datos de la bici) vive con
 * ella. La overlay queda para el árbol, la firma y la banda.
 */
/** The tiles are a static view tree, so they are **repainted** on every render: the
 *  day/night palette, the cyan of `🗺`/`🛣` when the panel is open, the red of
 *  `■`, which lives only while guiding (the same rule the phone column has). */
internal fun TftPanelOverlay.renderTiles(p: PanelSkin.Pal, night: Boolean) {
    ring.beginSection(PanelLayers.TILES)
    // The tile column lives on the panel map in **both** UI states: `N ◎ + −` move the panel's
    // own camera, `🗺 🛣` open the doors of the top slot, and `■` stops the guide. The `UI en TFT`
    // chip is inside the layers panel `🗺` opens, so a column that went out with the mirror off
    // left the switch with no way back (the rider read a bare map).
    //
    // A tile is drawn **only when it opens something that is on the screen**: a drawn tile is a
    // door `▲▼` walks and `●` presses, and a door with nothing behind is the dead button of P2
    // (see `PanelRing.visibleInOverlay`).
    //
    // - `■` is drawn **guiding** only: there is no guide to stop while planning.
    // - No `📍` tile: the chips row has **one** key, the pill `P` of this column (rule 2, one
    //   surface one key), and the pill is the door the rider sees when the search surface is drawn
    //   (empty card, [SearchRules]), so the door is never behind a tile. `▲▼` walks the pill first,
    //   `●` opens the row, `✕` (the last chip) closes it, and with the card loaded the pill is `View.GONE`
    //   and its key is not in the ring.
    // The stop tile is red in the phone and in the panel: it is a stop square, not an action tile.
    tilesBox.visibility = View.VISIBLE
    val keys = (0 until tilesBox.childCount).map { (tilesBox.getChildAt(it) as TextView).text.toString() }
        .filter { it != RemoteUiKeys.TILE_STOP || KoveState.navRunning.value }
    val section = RemoteUiKeys.SECTION_TFT_TILES
    val start = ring.pageStart(section, keys.size, tileRowsMax)
    val visible = keys.drop(start).take(tileRowsMax).toSet()
    ring.sectionViewport(section, "tejas", tilesBox, keys.size, tileRowsMax, vertical = true,
        rowsOf = { keys.map { listOf(it) } })
    for (i in 0 until tilesBox.childCount) {
        val v = tilesBox.getChildAt(i) as? TextView ?: continue
        val g = v.text.toString()
        val sel = when (g) {
            "🗺" -> KoveState.layersOpen.value
            "🛣" -> KoveState.routesOpen.value
            else -> false
        }
        v.visibility = if (g in visible) View.VISIBLE else View.GONE
        val lp = v.layoutParams as LinearLayout.LayoutParams
        val margin = if (g == keys.getOrNull(start)) 0 else skin.dp(KoveSpace.GAP.toInt())
        if (lp.topMargin != margin) {
            lp.topMargin = margin
            v.layoutParams = lp
        }
        v.background = skin.rounded(KoveShape.TILE, p.fill, KoveStroke.HAIR, p.border)
        v.setTextColor(if (g == "■") p.danger else if (sel) p.accent else p.ink)
    }
    // The field reading of the column: the tiles must stay **inside the band the rider can see**, so
    // the log prints the y range the column occupies and the **top of the bike-data strip** in the same
    // unit (window px). A tile painted under the strip is not on the screen (the ring refuses it), and
    // this is the line to read when the rider says "no veo las tejas": the factor in force, the tiles
    // painted, the px left above the strip and the rows of results that fit the band.
    post {
        val h = tilesBox.measuredHeight
        if (h > 0 && lastTilesBar != h) {
            lastTilesBar = h
            val on = (0 until tilesBox.childCount).filter { tilesBox.getChildAt(it).isVisible }
            val vis = on.joinToString(" ") { (tilesBox.getChildAt(it) as TextView).text.toString() }
            val top = tilesBox.top
            val bottom = top + h
            KoveLog.add(
                "TFT",
                "columna de tejas: $vis (${on.size} tejas visibles) de y $top a $bottom · teja " +
                    "${skin.dpf(KoveSize.TILE).toInt()} px · escala ${skin.scale} · espejo UI " +
                    "${if (KoveState.tftUiMirror.value) "on" else "off"} · la banda visible acaba en $bandBottom (la tira " +
                    "de datos de la bici empieza ahí) · quedan ${bandBottom - bottom} px por encima · " +
                    "el aviso del modo es un estallido pintado encima de la banda: " + burstEdgesLog() + " · " +
                    "filas de resultados que caben: $pillRowsMax",
            )
        }
    }
}
