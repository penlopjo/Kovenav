package es.penlopjo.kovenav.mirror

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.isNotEmpty
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.TftVisibleArea
import es.penlopjo.kovenav.kove.BleBonds
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSp

/**
 * **El árbol de la pantalla pintada de la Kove, montado por superficie.** Sale de `TftPanelOverlay.kt`
 * por la regla dura 9 de AGENTS.md: la overlay es la puerta pública del `MirrorService` (el `View` que
 * cuelga de la ventana), y el `init` que cuelga las cartas era un bloque de 175 líneas que mezclaba seis
 * superficies. Aquí cada función cuelga **una** superficie de la panel, con la medida de campo que la
 * surface paga escrita donde se lee, y la overlay queda para el trazado y la firma.
 *
 * **La regla que se conserva:** una superficie, un ancla. La carta de ruta cuelga bottom-start, la de
 * telemetría bottom-end, la columna de tiles top-end, el raíl top-start. Ninguna carta se cuelga dos
 * veces, y ninguna medida es un presupuesto: las bandas son las medidas ([TftPanelOverlay.bandTop],
 * [TftPanelOverlay.bandBottom]).
 */

/** La píldora de búsqueda: la lente, el texto, el `✕` y el micro, en una sola fila. La píldora es la
 *  **puerta** de la fila de chips (un rider con guantes no teclea en la pantalla de la Kove), así que la
 *  fila vive dentro de la píldora, y la píldora es la primera fila de la columna de búsqueda. */
internal fun TftPanelOverlay.buildPillRow() {
    pillRow.addView(pillLens, skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    pillRow.addView(pillText, skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    val clearLp = skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    clearLp.marginStart = skin.dp(KoveSpace.XS.toInt())
    clearLp.marginEnd = skin.dp(KoveSpace.XS.toInt())
    pillRow.addView(pillClear, clearLp)
    pillRow.addView(pillMic, skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    pill.addView(pillRow, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
}

/** La pila de la izquierda: la carta de radar (la flecha + el rótulo + el modo) y la carta de la línea
 *  progress, con el raíl. La pila es la **puerta** de las dos cartas, así que se recalcula cuando
 *  cualquiera de las dos se pintó ([TftPanelOverlay.renderAll]). */
internal fun TftPanelOverlay.buildRadarStackTree() {
    val circleLp = skin.lin(skin.dpf(KoveSize.CONTROL_CIRCLE).toInt(), skin.dpf(KoveSize.CONTROL_CIRCLE).toInt())
    circleLp.gravity = Gravity.CENTER
    radarCircle.gravity = Gravity.CENTER
    circleLp.marginEnd = skin.dp(KoveSpace.GAP.toInt())
    radarCard.addView(radarCircle, circleLp)
    val radarCol = LinearLayout(context).apply { orientation = skin.VERTICAL }
    radarCol.addView(radarTitle, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    radarCol.addView(radarLabel, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dpf(KoveSpace.XS).toInt() })
    radarCol.addView(radarMode, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dpf(KoveSpace.XS).toInt() })
    radarCard.addView(radarCol, skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

    // el banner del aviso de autonomía (Todo T1.3): va **el primero** del stack — un aviso de
    // repostaje es lo que el rider tiene que ver — y es solo lectura (no registra clave).
    rangeCard.addView(rangeText, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    radarStack.addView(rangeCard, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

    // el aviso del tiempo en ruta (Todo T1.4, receta C): junto al banner de autonomía (arriba del todo,
    // que es lo que el rider tiene que ver), y es solo lectura (no registra clave, norma dura 2).
    weatherCard.addView(weatherText, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    radarStack.addView(weatherCard, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

    // El aviso AEMET en ruta (Todo Fase D, D2): junto al aviso del tiempo (arriba del todo, que es
    // lo que el rider tiene que ver), y es solo lectura (no registra clave, norma dura 2).
    aemetCard.addView(aemetText, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    radarStack.addView(aemetCard, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

    // El rumbo a la siguiente parada (Todo T2.1, receta C): la carta horizontal (flecha + texto), junto
    // a los avisos (arriba del todo), y es solo lectura (no registra clave, norma dura 2).
    val waypointArrowLp =
        skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = skin.dp(KoveSpace.XS.toInt())
            gravity = Gravity.CENTER_VERTICAL
        }
    waypointCard.addView(waypointArrow, waypointArrowLp)
    waypointCard.addView(waypointText, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    radarStack.addView(waypointCard, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

    radarStack.addView(radarCard, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    // la línea: la carta vertical, con el rail (la columna estrecha que pinta [TftPanelSkin.LineView])
    // y las letras a la derecha, colgadas a la y del `lay` de la TFT.
    radarStack.addView(
        lineCard,
        skin.lin(skin.dpf(KoveSize.LINE_W).toInt(), lineCardHpx).apply {
            topMargin = skin.dp(KoveSpace.SM.toInt())
            bottomMargin = skin.dp(KoveSpace.SM.toInt())
        },
    )
    lineCard.addView(
        lineTitle,
        skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = skin.dp(KoveSpace.XS.toInt())
        },
    )
    val lineRow = skin.addRow(lineCard)
    lineRow.layoutParams = (lineRow.layoutParams as LinearLayout.LayoutParams).apply {
        height = 0
        weight = 1f
    }
    lineRow.addView(
        lineView,
        skin.lin(skin.dp((KoveSize.MARK_R * 2).toInt()), ViewGroup.LayoutParams.MATCH_PARENT).apply {
            marginEnd = skin.dp(KoveSpace.SM.toInt())
        },
    )
    lineRow.addView(lineLabels, skin.lin(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
}

/** La columna de búsqueda: la píldora, la fila de chips, los resultados y el spacer que la ancla abajo.
 *  **La carta de ruta no está en esta columna**: es la única superficie de ruta, pintada en planeación y
 *  guiando, y la columna de búsqueda se oculta guiando, así que una carta dentro de la columna
 *  desaparecería en el viaje. Cuelga bottom-start de la banda, la misma ancla de la carta del teléfono
 *  (ver [PhoneMapScreen]), para que el rider lea las rutas en el mismo sitio en los dos aparatos. */
internal fun TftPanelOverlay.buildSearchColumn() {
    planColumn.addView(
        pill,
        skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, skin.dpf(KoveSize.PILL_H).toInt())
            .apply { topMargin = pillTopMarginPx.toInt() },
    )
    planColumn.addView(chipsBox, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    planColumn.addView(resultsBox, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    // The weight spacer keeps the search column bottom-anchored in the band; the route card is
    // **not** in this column: it is the only route surface, painted in planning **and** guiding
    // (`renderRouteCard`), while the search column is hidden guiding, so a card inside the
    // column would disappear on the ride. It hangs **bottom-left** of the band, the same anchor
    // the phone card has (see [PhoneMapScreen]), so the rider reads the routes in the same place
    // on the phone and on the bike screen.
    planColumn.addView(View(context), skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
}

/** Las cuatro cartas que cuelgan del lienzo: el clip de la columna de búsqueda, la carta de ruta, la de
 *  telemetría y la carta de capas. **Las anclas son físicas**: la carta de telemetría cuelga del borde de
 *  abajo a la derecha (la misma ancla del teléfono), la de capas del borde de arriba a la derecha, y la de
 *  ruta bottom-left. La búsqueda y la guía pagan las paredes medidas de las demás cartas. */
internal fun TftPanelOverlay.attachPanelCards() {
    addView(planClip, skin.fl(ViewGroup.LayoutParams.MATCH_PARENT, strip).apply { topMargin = bandTop })
    planClip.addView(searchClip, skin.fl(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    searchClip.addView(planColumn, skin.fl(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    planClip.addView(
        routeCard,
        skin.fl(
            skin.dpf(KoveSize.PANEL_W).toInt() - skin.dpf(KoveSize.PANEL_INSET).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START,
        ).apply {
            marginStart = skin.dp(KoveSpace.PAD.toInt())
            bottomMargin = 0
        },
    )
    // **La carta de telemetría cuelga del borde de abajo a la derecha** (A35, y la corrección del rider del
    // 2026-11-27: **más pequeña**, **a la derecha** y **sin rótulo**), la misma ancla
    // del teléfono (`Gravity.BOTTOM | END`). Ambas cartas quedan dentro de la banda visible, lado a lado.
    addView(
        telemetryCard,
        skin.fl(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END,
        ).apply {
            marginEnd = skin.dp(KoveSpace.PAD.toInt())
            bottomMargin = MirrorService.TFT_HEIGHT - bandBottom
        },
    )
    addView(radarClip, skin.fl(
        skin.dpf(KoveSize.GUIDE_CARD_W).toInt(),
        strip,
        Gravity.TOP or Gravity.START,
    ).apply {
        topMargin = bandTop + skin.dp(KoveSpace.PAD.toInt())
        // la columna de la izquierda cuelga **pegada** al borde del panel (`LINE_EDGE`), la misma
        // medida que la carta del teléfono: el raíl es una escala, no una carta flotante
        marginStart = skin.dp(KoveSpace.LINE_EDGE.toInt())
    })
    radarClip.addView(radarStack, skin.fl(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    // The layers panel is 300 dp wide on the phone; on the panel the 12 dp margins eat
    // into that, so the card is measured with the width the strip leaves, and its chip rows
    // wrap inside it. The **bottom** anchor is the physical strip top, not the screen bottom:
    // the bike-data strip is painted over the video, so a card that reaches the screen bottom is
    // a card the rider cannot read.
    // The card stays beside the tile column; the guidance stack pays its measured lower edge.
    addView(
        layersCard,
        skin.fl(
            MirrorService.TFT_WIDTH - tilesW - skin.dp(KoveSpace.PAD.toInt()) * 3,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END,
        ).apply {
            // The phone anchors the layers panel at the **top-end** with 12 dp of margins, so the
            // Kove card has the same anchor. The old bottom-end anchor landed the card on top of
            // the route card (the two cards pay `PANEL_W - PANEL_INSET` of width, and the band is
            // 600 px wide): that is the cover the rider reads.
            //
            // The card wraps its contents; the rail and search pay its measured height.
            topMargin = bandTop
            marginEnd = tilesW + skin.dp(KoveSpace.PAD.toInt()) * 2
        },
    )
}

/** **La hoja del roadbook** (Todo T4.2, lote 2d rehecho): opaca y a lienzo completo. Se cuelga
 *  **después** de todas las cartas (incluida la columna de teselas): cuando hay roadbook cargado
 *  la TFT pinta las viñetas, no el mapa; sin roadbook la hoja queda `GONE` ([renderRoadbook]) y
 *  el panel vuelve. Sólo lectura: sin clave de anillo (norma dura 2). */
internal fun TftPanelOverlay.attachRoadbookSheet() {
    roadbookSheet.addView(
        roadbookHeader,
        skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
    )
    roadbookSheet.addView(
        roadbookRows,
        skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
    )
    addView(
        roadbookSheet,
        skin.fl(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.TOP or Gravity.START,
        ),
    )
    // La tira en PDF (Todo T4.2, lote 5) cuelga **encima** de la hoja OpenRally: cuando hay PDF
    // cargado, [renderRoadbook] esconde su hoja y la TFT pinta la tira de imagen entera.
    addView(
        pdfSheet,
        skin.fl(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.TOP or Gravity.START,
        ),
    )
}

/** La columna de tiles, en el borde derecho bajo el strip de arriba: la columna del teléfono, para que
 *  el anillo llegue a la cámara y a las dos panel con el teléfono dormido en el bolsillo. Las claves son
 *  los **glifos** por los que el tile del teléfono anilla, así que el anillo del tile del teléfono y el del
 *  tile de la panel son **un solo anillo** (norma dura 2). La fila de chips tiene una sola clave, la
 *  píldora: no hay tile `📍`. */
internal fun TftPanelOverlay.buildTileColumn() {
    // The tile column, at the right edge under the top strip: the phone's column, so the
    // ring reaches the camera and the two panels with the phone asleep in the pocket. The
    // keys are the **glyphs** the phone tiles ring by, so the ring on the phone tile and
    // the ring on the panel tile are one ring.
    listOf(
        tile(RemoteUiKeys.TILE_NORTH, RemoteUiKeys.TILE_NORTH, "Norte (subir la cámara al norte)") { ops.north() },
        tile(RemoteUiKeys.TILE_CENTER, RemoteUiKeys.TILE_CENTER, "Centrar en el rider") { ops.center() },
        tile(RemoteUiKeys.TILE_ZOOM_IN, RemoteUiKeys.TILE_ZOOM_IN, "Zoom más") { ops.zoomIn() },
        tile(RemoteUiKeys.TILE_ZOOM_OUT, RemoteUiKeys.TILE_ZOOM_OUT, "Zoom menos") { ops.zoomOut() },
        tile(RemoteUiKeys.TILE_LAYERS, RemoteUiKeys.TILE_LAYERS, "Panel de capas") { ops.layers() },
        // `🛣` of the phone's column: the routes panel, the second door of the top-right slot.
        // It is drawn in the two modes, because swapping a route mid-ride is the point of the
        // panel (the route card of the panel is hidden while guiding). No `📍` tile: the chips row
        // has one key, the pill (`P`), as the phone column has.
        tile(RemoteUiKeys.TILE_ROUTES, RemoteUiKeys.TILE_ROUTES, "Panel de rutas") { ops.routes() },
        tile(RemoteUiKeys.TILE_STOP, RemoteUiKeys.TILE_STOP, "Parar la guía") { ops.stopNav() },
    ).forEach { t ->
        val lp = skin.lin(skin.dpf(KoveSize.TILE).toInt(), skin.dpf(KoveSize.TILE).toInt())
        // The column: tiles pay a gap **between** them along y, so 8 tiles + 7 gaps must fit the band.
        if (tilesBox.isNotEmpty()) lp.topMargin = skin.dp(KoveSpace.GAP.toInt())
        tilesBox.addView(t, lp)
    }

    addView(
        tilesBox,
        skin.fl(tilesW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.TOP).apply {
            // The band top **is** the inset (the turn arrow occupies y 0..128), so the column pays no
            // extra inset: with PAD the 8 tiles at 0.7 ended at y 784.8, under the strip.
            topMargin = bandTop
            marginEnd = skin.dp(KoveSpace.PAD.toInt())
        },
    )
}

internal fun TftPanelOverlay.attachGuidance() {
    // La cabecera y el pie cuelgan de los bordes **visibles** del lienzo, no del lienzo en bruto:
    // el chrome del firmware se come el techo y el suelo del vídeo (foto de campo 2026-12-10
    // `PantallaNoche.jpg`: la cabecera salía comida por la barra y el pie entero bajo la inferior),
    // y el relleno flush viejo se fijaba una sola vez en el attach con un `bandTop` medido con la
    // cabecera todavía GONE. El contenido se envuelve con el hueco de diseño.
    val gap = skin.dp(KoveSpace.SM.toInt())
    guidance.header.setPadding(
        guidance.header.paddingLeft,
        gap,
        guidance.header.paddingRight,
        gap,
    )
    addView(guidance.header, skin.fl(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = KoveState.tftVisibleInsets.value.top
        marginStart = TftVisibleArea.SIDE_PX
        marginEnd = TftVisibleArea.SIDE_PX
    })
    guidance.footer.setPadding(
        guidance.footer.paddingLeft,
        gap,
        guidance.footer.paddingRight,
        gap,
    )
    addView(guidance.footer, skin.fl(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
        bottomMargin = KoveState.tftVisibleInsets.value.bottom
        marginStart = TftVisibleArea.SIDE_PX
        marginEnd = TftVisibleArea.SIDE_PX
    })
}

/** Las dos puertas estáticas de la píldora: la píldora abre la fila de chips, el `✕` borra la búsqueda.
 *  Las dos son estáticas (las vistas de la píldora viven toda la sesión), y el `✕` sale del anillo cuando
 *  la píldora está vacía, porque su vista está `GONE`. La clave de la píldora responde a la misma puerta
 *  que el teléfono: con la carta cargada [TftPanelRender.renderPill] pone la píldora `GONE`, y
 *  `PanelRing.visibleInOverlay` rechaza la clave cuyo contenedor no está pintado, así que `▲▼` no puede
 *  pararse en una píldora que el rider no está mirando. */
internal fun TftPanelOverlay.registerPillKeys() {
    // The pill is a **door**, not a keyboard: pressing the ringed pill opens the chip row,
    // because a rider with gloves cannot type on the bike screen. Its `✕` clears the query.
    // The two keys are static (the views of the pill live the whole session), and `✕` goes
    // out of the ring when the pill is empty, because its view is GONE. The pill key answers the
    // same gate the phone answers: with the card loaded [renderPill] puts the pill `GONE`, and
    // `PanelRing.visibleInOverlay` refuses a key whose container is not drawn, so `▲▼` cannot stop
    // on a pill the rider is not looking at.
    ring.ringSpec(RemoteUiKeys.PILL, "Buscar lugar", pill, { ops.openChips() }, static = true)
    ring.ringSpec(RemoteUiKeys.PILL_CLEAR, "Borrar búsqueda", pillClear, { ops.clearQuery() }, static = true)
}
