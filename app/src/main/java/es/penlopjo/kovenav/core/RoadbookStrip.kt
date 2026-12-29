package es.penlopjo.kovenav.core

/**
 * Lote 2a de T4.2: las reglas puras de la tira del roadbook (Todo `docs/roadbook.md`).
 *
 * La tira se lee en orden de fichero ([OpenRally.partials] lo documenta); aquí vive sólo
 * qué fila manda ahora, cómo avanza con el GPS, cómo se desplaza la ventana y cuándo el
 * avance automático pisa la corrección manual del rider. Ninguna de estas reglas vive en
 * un layout (norma dura 3).
 */
object RoadbookStrip {
    /** Radio en metros a partir del cual el GPS considera «llegada» a una fila con坐标. */
    const val ARRIVE_RADIUS_M = 150.0

    /** Última fila cuya distancia acumulada ya quedó detrás del recorrido dado. */
    fun currentIndex(rows: List<OpenRally.Row>, traveled: Double): Int {
        var idx = 0
        for (i in rows.indices) if (rows[i].distance <= traveled) idx = i
        return idx
    }

    /** Fila siguiente de la tira, o null al final. */
    fun nextRow(rows: List<OpenRally.Row>, index: Int): OpenRally.Row? =
        rows.getOrNull(index + 1)

    /** Kilómetros (o millas, según [OpenRally.Book.units]) que faltan para la fila siguiente. */
    fun gapToNext(rows: List<OpenRally.Row>, index: Int, traveled: Double): Double =
        nextRow(rows, index)?.let { it.distance - traveled } ?: 0.0

    /** Una fila tiene coordenadas cuando lat/lon no son el 0,0 del ejemplo oficial: sin
     *  coordenadas no hay avance por GPS posible y la tira manda a mano. */
    fun hasCoords(row: OpenRally.Row): Boolean =
        row.lat != 0.0 || row.lon != 0.0

    /** Avance por GPS: si el rider está dentro de [ARRIVE_RADIUS_M] de la fila siguiente
     *  (con coordenadas), la tira avanza a ella; si no, se queda donde estaba. */
    fun advanceByGps(
        rows: List<OpenRally.Row>,
        index: Int,
        riderLat: Double,
        riderLon: Double,
    ): Int {
        val next = nextRow(rows, index) ?: return index
        if (!hasCoords(next)) return index
        val d = Geo.meters(riderLat, riderLon, next.lat, next.lon)
        return if (d <= ARRIVE_RADIUS_M) index + 1 else index
    }

    /** Ventana de filas pintada: [count] filas a partir de [top], recortada a la tira. */
    fun visibleWindow(rows: List<OpenRally.Row>, top: Int, count: Int): List<OpenRally.Row> {
        if (rows.isEmpty() || count <= 0) return emptyList()
        val start = top.coerceIn(0, maxOf(0, rows.size - 1))
        return rows.subList(start, minOf(rows.size, start + count))
    }

    /** La hoja a lienzo completo de la TFT pinta una fila antes de la actual y veinte después:
     *  con la tipografía de tira del lienzo (600x1024) entran casi todas las viñetas de un
     *  roadbook de rally, y la hoja no deja hueco muerto bajo la última. */
    const val SHEET_BEFORE = 1
    const val SHEET_AFTER = 20

    /** Una viñeta de la hoja: la fila y si es la que se pinta como actual. */
    data class SheetRow(val row: OpenRally.Row, val current: Boolean)

    /** Ventana de la hoja a lienzo completo ([TftPanelOverlay.renderRoadbook]): delimitada y
     *  marcada, pura como el resto de la tira (norma dura 3). */
    fun sheetWindow(
        rows: List<OpenRally.Row>,
        eff: Int,
        before: Int = SHEET_BEFORE,
        after: Int = SHEET_AFTER,
    ): List<SheetRow> {
        if (rows.isEmpty()) return emptyList()
        val first = (eff - before).coerceIn(0, maxOf(0, rows.size - 1))
        val last = minOf(rows.size, first + before + after + 1)
        return (first until last).map { SheetRow(rows[it], it == eff) }
    }

    /** UP/DOWN del manillar mueven la hoja cuando esta se pinta en la TFT (campo 2026-12-29):
     *  una carta tapada no necesita zoom, y el rider lee el roadbook con el pulgar del manillar.
     *  Pura para el test (norma dura 3): la misma regla la leen el manillar y, cuando llegue su
     *  puerta, el panel. */
    fun sheetOwnsKeys(uiMirrored: Boolean, hasPdf: Boolean, hasBook: Boolean): Boolean =
        uiMirrored && (hasPdf || hasBook)

    /** Fila que se pinta como «actual»: la del GPS más la corrección manual del rider. */
    fun effectiveIndex(gpsIndex: Int, manualOffset: Int, rowCount: Int): Int =
        (gpsIndex + manualOffset).coerceIn(0, maxOf(0, rowCount - 1))

    /** La corrección manual se borra cuando el GPS alcanza (o pasa) la fila elegida a mano
     *  ([baseIndex] es la fila del GPS en el momento del desplazamiento): la tira no puede
     *  quedarse detrás de la moto por un desplazamiento viejo. */
    fun resetOffsetWhenReached(gpsIndex: Int, baseIndex: Int, manualOffset: Int): Int =
        if (manualOffset == 0 || gpsIndex >= baseIndex + manualOffset) 0 else manualOffset

    /** La palabra que la fila escribe en las dos superficies: el nombre si lo lleva, si no la
     *  nota, si no nada. Una sola mesa para el móvil y la TFT (norma dura 3).
     *
     *  Una nota que empieza por `<` o por `data:` no es texto: el GPX de ejemplo oficial mete el
     *  `<svg>` del tulipán dentro de `openrally:notes`, y el export TerraPirata / Rally Navigator 2
     *  (el que lee `woutervddn/rally-roadbook-reader`) mete el PNG del tulipán en ambas casillas;
     *  pintarlos como palabra son fichas «0.6 km · <svg>…» o «0.6 km · data:image/png;base64,…».
     *  Esas notas son dibujo, no etiqueta: se ignoran. */
    fun labelOf(row: OpenRally.Row): String =
        row.name?.takeIf { it.isNotBlank() } ?: row.notes?.trim()?.takeIf {
            it.isNotBlank() && !it.startsWith("<") && !it.startsWith("data:")
        } ?: ""

    /** La **lectura pintada** de la tira para la firma del panel (`PanelLayers.Sig.roadbook`):
     *  la ventana de filas con su etiqueta, la fila efectiva y la corrección manual. Vacía si la
     *  tira está vacía: un roadbook que no pinta nada no repinta la sección. El latido de la GPS
     *  no entra: la firma es la lectura pintada, no el estado crudo (la regla de `TftPanelSig`). */
    fun sigText(book: OpenRally.Book, eff: Int, offset: Int): String {
        if (book.rows.isEmpty()) return ""
        val first = (eff - 1).coerceIn(0, book.rows.size - 1)
        val lines = visibleWindow(book.rows, first, 5).joinToString(" / ") { row ->
            val label = labelOf(row)
            if (label.isEmpty()) "${row.distance}" else "${row.distance} $label"
        }
        return "$first|$eff|$offset|$lines"
    }
}