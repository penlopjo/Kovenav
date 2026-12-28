package es.penlopjo.kovenav.core

import android.content.Context
import android.net.Uri
import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.ui.Prediction
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Imports touring routes into KoveNav: GPX (`wpt`, `trkpt`) and KML (`Placemark` point
 * and `LineString`/`Polygon` coordinate lists). The imported points become route
 * waypoints, and their coordinates are registered in [RouteStore] so the TFT panel
 * draws the line the same second the file is picked — no Places call needed, the file
 * already has the coordinates.
 *
 * A GPX written by [buildGpx] (`creator="KoveNav"`) carries the same points twice
 * (`wpt` + `trkpt`, because some apps only read tracks), so re-importing one of those
 * files with the generic reader would double every stop: those files go through
 * [parseKoveNavGpx], a pure reader that takes only the `wpt`.
 *
 * A long tour GPX has hundreds of track points; the Kove panel draws them all, so
 * [simplify] keeps the route readable: every `stride`-th point, always keeping the
 * first, the last, and the named waypoints.
 */
object GpxKml {

    /** One imported point, in the order it appears in the file. `ele` es la altitud en metros
     *  que el GPX traía (`<ele>`, Todo T3.1): el perfil de altitud la lee para no llamar a
     *  Valhalla `/height`; `null` si el fichero no la traía. */
    data class Point(val lat: Double, val lon: Double, val name: String, val ele: Double? = null)

    /** El elemento GPX/KML del que salió un punto: la reparación (Todo Fase D, D4) corta en las
     *  fronteras de elemento y sólo mide huecos dentro de un track grabado; una ruta planificada
     *  (`<rte>`) separa sus `rtept` a kilómetros y eso no es un hueco (campo 2026-12-28). */
    enum class Kind { WPT, TRK, RTE, KML }

    /** Los puntos del fichero con su elemento: dos listas paralelas del mismo largo. */
    data class Tagged(val points: List<Point>, val kinds: List<Kind>)

    /** Parses the file text. The format is picked by the tag that shows up first.
     *
     *  **A JSON object/array, or a string that is not XML, is an OSM router reply** (GeoJSON
     *  `LineString`, encoded polyline): the road goes to [OsmRoute], and its points become
     *  waypoints like any file, so the phone overlay and the TFT paint it with the same code the
     *  GPX import uses. XML (GPX/KML) is read here: the XML reader needs Android, so the JVM test
     *  never walks this branch ([OsmRouteTest] proves the two decoders). */
    fun parse(text: String, fileName: String): List<Point> = parseTagged(text, fileName).points

    /** [parse] con el elemento de cada punto: la puerta de importación lo pasa a [RouteRepair]. */
    fun parseTagged(text: String, fileName: String): Tagged {
        val t = text.trim()
        if (isKoveNavGpx(t)) {
            val pts = parseKoveNavGpx(t, fileName)
            return Tagged(pts, List(pts.size) { Kind.WPT })
        }
        if (t.isNotEmpty() && !t.startsWith("<")) {
            val pts = OsmRoute.decode(text, fileName).map { Point(it.latitude, it.longitude, "") }
            if (pts.isEmpty()) {
                KoveLog.add("route", "$fileName no tenía puntos (polyline/GeoJSON)")
            } else {
                KoveLog.add("route", "$fileName: ${pts.size} punto(s) de la ruta del router")
            }
            return Tagged(pts, List(pts.size) { Kind.TRK })
        }
        return try {
            val parser = XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(StringReader(text))
            val points = mutableListOf<Point>()
            val kinds = mutableListOf<Kind>()
            var tag = parser.nextTag()
            var name = ""
            var depthTrack = 0
            var kind = Kind.WPT
            while (tag != XmlPullParser.END_DOCUMENT) {
                val t = parser.name
                when (parser.eventType) {
                    XmlPullParser.START_TAG -> when (t) {
                        "wpt", "trkpt", "rtept", "waypoint", "Placemark" -> {
                            depthTrack += 1
                            name = ""
                            kind = when (t) {
                                "trkpt" -> Kind.TRK
                                "rtept" -> Kind.RTE
                                "Placemark" -> Kind.KML
                                else -> Kind.WPT
                            }
                            val lat = parser.getAttributeValue(null, "lat")?.toDoubleOrNull()
                            val lon = parser.getAttributeValue(null, "lon")?.toDoubleOrNull()
                            if (lat != null && lon != null) {
                                points.add(Point(lat, lon, name))
                                kinds.add(kind)
                            }
                        }
                        "name", "title" -> name = parser.nextText().trim()
                        "ele" -> {
                            // La altitud del GPX (Todo T3.1): vive dentro de wpt/trkpt/rtept;
                            // si aún no hay punto, no hay cola a la que engancharla y se ignora.
                            if (depthTrack > 0 && points.isNotEmpty()) {
                                val e = parser.nextText().trim().toDoubleOrNull()
                                if (e != null) points[points.lastIndex] = points.last().copy(ele = e)
                            }
                        }
                        "coordinates" -> {
                            // KML: "lon,lat,alt lon,lat,alt …" (one string, space separated)
                            val raw = parser.nextText().trim().split(Regex("\\s+"))
                            raw.forEach { chunk ->
                                val parts = chunk.split(",")
                                if (parts.size >= 2) {
                                    val lon = parts[0].toDoubleOrNull()
                                    val lat = parts[1].toDoubleOrNull()
                                    // El KML también trae la altitud en la cadena de coordenadas
                                    // ("lon,lat,alt", Todo T3.1).
                                    val ele = if (parts.size >= 3) parts[2].toDoubleOrNull() else null
                                    if (lon != null && lat != null) {
                                points.add(Point(lat, lon, name, ele))
                                kinds.add(Kind.KML)
                            }
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> if (t == "wpt" || t == "trkpt" || t == "rtept" || t == "Placemark") {
                        depthTrack = maxOf(0, depthTrack - 1)
                        // GPX `wpt` carries the lat/lon as attributes; the name tag is
                        // inside, so the last seen name is attached to the last point.
                        if (name.isNotEmpty() && points.isNotEmpty() && points.last().name.isEmpty()) {
                            points[points.lastIndex] = points.last().copy(name = name)
                        }
                    }
                }
                tag = parser.next()
            }
            if (points.isEmpty()) {
                KoveLog.add("route", "$fileName no tenía puntos (wpt/trkpt/rtept/coordinates)")
            }
            Tagged(points, kinds)
        } catch (e: Exception) {
            KoveLog.add("route", "analizar $fileName falló: ${e.message}")
            Tagged(emptyList(), emptyList())
        }
    }

    /** Writes the GPX text of [points]: one `<wpt>` per point plus the same points as a
     *  `<trk>` segment (apps that only read tracks need it). Pure — no Android — so the
     *  JVM test does the round trip [buildGpx] → [parseKoveNavGpx]. */
    fun buildGpx(points: List<Point>, date: Date): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<gpx version="1.1" creator="KoveNav" xmlns="http://www.topografix.com/GPX/1/1">""")
        appendLine("""<metadata><name>KoveNav route</name><time>${
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).format(date)
        }</time></metadata>""")
        points.forEach { p ->
            val eleTag = p.ele?.let { "<ele>${eleText(it)}</ele>" }.orEmpty()
            appendLine(
                """<wpt lat="${p.lat}" lon="${p.lon}"><name>${
                    p.name.escapeXml()
                }</name>$eleTag</wpt>""",
            )
        }
        appendLine("""<trk><name>KoveNav</name><trkseg>""")
        points.forEach { p ->
            val eleTag = p.ele?.let { "<ele>${eleText(it)}</ele>" }.orEmpty()
            appendLine("""<trkpt lat="${p.lat}" lon="${p.lon}"><name>${p.name.escapeXml()}</name>$eleTag</trkpt>""")
        }
        appendLine("""</trkseg></trk>""")
        appendLine("""</gpx>""")
    }

    /** True when the text is a GPX written by [buildGpx] (`creator="KoveNav"`). */
    fun isKoveNavGpx(text: String): Boolean =
        GPX_OPEN_RE.find(text)?.value?.let { CREATOR_KOVE_NAV_RE.containsMatchIn(it) } == true

    /** Reads a KoveNav GPX export with a pure regex parser (`XmlPullParser` needs Android,
     *  so the JVM test never walks it): only `<wpt>` elements are taken, so re-importing
     *  an export never duplicates the stops. */
    fun parseKoveNavGpx(text: String, fileName: String): List<Point> {
        val points = WPT_BLOCK_RE.findAll(text).mapNotNull { m ->
            val attrs = m.groupValues[1]
            val lat = ATTR_LAT_RE.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null
            val lon = ATTR_LON_RE.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null
            val name = NAME_RE.find(m.groupValues[2])?.groupValues?.get(1)?.unescapeXml().orEmpty()
            val ele = ELE_RE.find(m.groupValues[2])?.groupValues?.get(1)?.toDoubleOrNull()
            Point(lat, lon, name, ele)
        }.toList()
        if (points.isEmpty()) {
            KoveLog.add("route", "$fileName no tenía puntos (wpt de un GPX KoveNav)")
        }
        return points
    }

    private val GPX_OPEN_RE = Regex("""<gpx\b[^>]*>""")
    private val CREATOR_KOVE_NAV_RE = Regex("""creator\s*=\s*["']KoveNav["']""")
    private val WPT_BLOCK_RE = Regex("""<wpt\b([^>]*)>(.*?)</wpt>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val ATTR_LAT_RE = Regex("""\blat\s*=\s*"([^"]+)"""")
    private val ATTR_LON_RE = Regex("""\blon\s*=\s*"([^"]+)"""")
    private val NAME_RE = Regex("""<name>(.*?)</name>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val ELE_RE = Regex("""<ele>\s*([^<]+?)\s*</ele>""")

    /** La altitud como el GPX la escribe: entera si es entera, si no un decimal, **con punto**
     *  (`Locale.US`): un separador decimal con coma rompería el fichero para otros lectores. */
    private fun eleText(v: Double): String =
        if (v % 1.0 == 0.0) String.format(Locale.US, "%.0f", v) else String.format(Locale.US, "%.1f", v)

    private fun String.escapeXml(): String =
        replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun String.unescapeXml(): String {
        // `src` is the receiver: inside `buildString` the bare `length`/`indexOf` would
        // resolve to the StringBuilder being built (0 at the start, so the loop never ran).
        val src = this
        return buildString {
            var i = 0
            while (i < src.length) {
                val c = src[i]
                if (c == '&') {
                    val end = src.indexOf(';', i)
                    if (end > i) {
                        val entity = src.substring(i + 1, end)
                        val decoded = when {
                            entity == "amp" -> "&"
                            entity == "lt" -> "<"
                            entity == "gt" -> ">"
                            entity == "quot" -> "\""
                            entity == "apos" -> "'"
                            entity.startsWith("#x") || entity.startsWith("#X") ->
                                entity.substring(2).toIntOrNull(16)?.let { String(Character.toChars(it)) }
                            entity.startsWith("#") ->
                                entity.substring(1).toIntOrNull()?.let { String(Character.toChars(it)) }
                            else -> null
                        }
                        if (decoded != null) {
                            append(decoded)
                            i = end + 1
                            continue
                        }
                    }
                }
                append(c)
                i++
            }
        }
    }

    /** Keeps one of every [stride] points, plus first, last and named waypoints. */
    fun simplify(points: List<Point>, stride: Int = 8): List<Point> {
        if (points.size <= stride) return points
        val out = mutableListOf<Point>()
        points.forEachIndexed { i, p ->
            if (i == 0 || i == points.lastIndex || p.name.isNotEmpty() || i % stride == 0) out.add(p)
        }
        return out
    }

    /** The synthetic place id of a map point: `coord:lat,lng`, the key
     *  [es.penlopjo.kovenav.ui.coordPin] reads and the SDK takes as a plain `LatLng`
     *  (`NavDestination` with no place id). The id is a **key**, not a word: `"%.5f"`
     *  follows the phone's locale, and on a Spanish phone it writes `coord:40,00000,-1,50000`,
     *  which `coordPin()` cannot split (its `split(",")` gives 4 chunks → null), so the stop
     *  loses its coordinates when exporting the GPX and when guiding. The key is written with
     *  `Locale.US`; the `secondary` stays local, that is the word the rider reads. */
    fun coordId(lat: Double, lng: Double): String = "coord:%.5f,%.5f".format(Locale.US, lat, lng)

    /** The stops of an imported file, in file order: one `coord:` pin per point with the name
     *  in `primary` (Todo T0.2). The old `import:file:i` ids are not Places place ids: the SDK
     *  builder accepts any non-empty string, but the routing backend cannot resolve them and
     *  the guidance loses the imported stops. A point that repeats the coordinates of a
     *  previous one is **dropped**: a closed track (start = end) would otherwise carry two
     *  stops with the same key, and the ring rows and the `✕` key by place id (no suffix goes
     *  into the coord id: `coordPin()` requires exactly `lat,lng`). The fallback name of a
     *  nameless point counts the kept stops, so the numbering does not skip. */
    fun routeOf(name: String, pts: List<Point>): List<Prediction> {
        val kept = pts.distinctBy { coordId(it.lat, it.lon) }
        return kept.mapIndexed { i, p ->
            Prediction(
                placeId = coordId(p.lat, p.lon),
                primary = p.name.ifEmpty { "$name · ${i + 1}" },
                secondary = "%.5f, %.5f".format(p.lat, p.lon),
                // La altitud del fichero viaja con la parada (Todo T3.1): el perfil de altitud
                // la lee de la carta sin llamar a Valhalla `/height`.
                ele = p.ele,
            )
        }
    }

    /** The SDK publishes no maximum number of destinations (javadoc of 8.1.0), so this is a
     *  **conservative warning line, not a cutoff**: with many stops the guidance may drop some
     *  and the rider should know before pressing `Seguir`, instead of the silent failure the
     *  fake place ids used to cause (Todo T0.2). */
    const val MANY_STOPS = 25

    /** The warning line of an import with more than [MANY_STOPS] stops; null when there is
     *  nothing to warn about. */
    fun manyStopsLine(n: Int): String? =
        if (n > MANY_STOPS) {
            "la ruta importada tiene $n paradas: la guía del SDK puede recortar paradas, la carretera importada se pinta entera"
        } else {
            null
        }

    /** Reads a picked content uri into route stops, with coordinates registered. **It does not
     *  write the card** (Todo T1.1): the caller picks the door — `RouteOps.appendStops` to add
     *  them to the card, `RouteOps.replaceRoute` to replace it (hard rule 6). Empty when the
     *  file had no points (the log says why). */
    fun importStops(context: Context, uri: Uri): List<Prediction> {
        val name = uri.lastPathSegment ?: "ruta"
        val text = try {
            context.contentResolver.openInputStream(uri)?.use { it.readToString() }
        } catch (e: Exception) {
            KoveLog.add("route", "abrir $name falló: ${e.message}")
            null
        } ?: return emptyList()
        return stopsOfText(text, name)
    }

    /** The stops of file text already read (Todo T1.1): parse, repair the broken lines (Todo
     *  Fase D, D4, `RouteRepair`), simplify, register the `coord:` coordinates, publish the
     *  envelope and log — **without writing the card**, so the share flow and the picker walk one
     *  pipeline and the write goes through `RouteOps`. The envelope keeps **all** the simplified
     *  points, including the closing one a closed track drops from the stops: the road is drawn
     *  whole, the stops are the key. */
    fun stopsOfText(text: String, name: String): List<Prediction> {
        val tagged = parseTagged(text, name)
        val raw = tagged.points
        // Todo Fase D, D4 — Route Repair: los ficheros de editores de GPX mezclan `<rte>` con
        // `<trk>` o varios tracks, y `parse` los aplana todos en una lista; la carta dibujaba el
        // salto y las paradas salían basura. Si la lista tiene roturas **estructurales** (más de
        // un segmento o un zigzag enderezable), `RouteRepair` corta y se queda con la línea de
        // verdad; una importación sana (`structural == false`) no se toca. Cada reparación deja
        // su línea en el log (norma dura 5, área `route`).
        val repaired = RouteRepair.repair(raw, tagged.kinds)
        val pts = simplify(if (repaired.structural) repaired.points else raw)
        if (pts.isEmpty()) return emptyList()
        if (repaired.structural) KoveLog.add("route", "$name: ${repaired.line()}")
        val stops = routeOf(name, pts)
        stops.forEach { p ->
            // The file already has the coordinates: no Places call needed.
            OsmRecalc.manualCoord(p.placeId)?.let { RouteStore.rememberCoord(p.placeId, it.first, it.second) }
        }
        // The imported line is the road, so it is published as the envelope: the phone overlay,
        // the TFT paint and the framing (`MapCentre.frameOf`, 5 % margin) read the same points.
        OsmRoute.publish(pts.map { LatLng(it.lat, it.lon) }, "ruta importada de $name")
        KoveLog.add("route", "$name: ${stops.size} parada(s) leídas del fichero")
        manyStopsLine(stops.size)?.let { KoveLog.add("route", it) }
        return stops
    }

    private fun java.io.InputStream.readToString(): String =
        readBytes().toString(Charsets.UTF_8)
}
