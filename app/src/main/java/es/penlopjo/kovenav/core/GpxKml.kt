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

    /** One imported point, in the order it appears in the file. */
    data class Point(val lat: Double, val lon: Double, val name: String)

    /** Parses the file text. The format is picked by the tag that shows up first.
     *
     *  **A JSON object/array, or a string that is not XML, is an OSM router reply** (GeoJSON
     *  `LineString`, encoded polyline): the road goes to [OsmRoute], and its points become
     *  waypoints like any file, so the phone overlay and the TFT paint it with the same code the
     *  GPX import uses. XML (GPX/KML) is read here: the XML reader needs Android, so the JVM test
     *  never walks this branch ([OsmRouteTest] proves the two decoders). */
    fun parse(text: String, fileName: String): List<Point> {
        val t = text.trim()
        if (isKoveNavGpx(t)) return parseKoveNavGpx(t, fileName)
        if (t.isNotEmpty() && !t.startsWith("<")) {
            val pts = OsmRoute.decode(text, fileName).map { Point(it.latitude, it.longitude, "") }
            if (pts.isEmpty()) {
                KoveLog.add("route", "$fileName no tenía puntos (polyline/GeoJSON)")
            } else {
                KoveLog.add("route", "$fileName: ${pts.size} punto(s) de la ruta del router")
            }
            return pts
        }
        return try {
            val parser = XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(StringReader(text))
            val points = mutableListOf<Point>()
            var tag = parser.nextTag()
            var name = ""
            var depthTrack = 0
            while (tag != XmlPullParser.END_DOCUMENT) {
                val t = parser.name
                when (parser.eventType) {
                    XmlPullParser.START_TAG -> when (t) {
                        "wpt", "trkpt", "waypoint", "Placemark" -> {
                            depthTrack += 1
                            name = ""
                            val lat = parser.getAttributeValue(null, "lat")?.toDoubleOrNull()
                            val lon = parser.getAttributeValue(null, "lon")?.toDoubleOrNull()
                            if (lat != null && lon != null) points.add(Point(lat, lon, name))
                        }
                        "name", "title" -> name = parser.nextText().trim()
                        "coordinates" -> {
                            // KML: "lon,lat,alt lon,lat,alt …" (one string, space separated)
                            val raw = parser.nextText().trim().split(Regex("\\s+"))
                            raw.forEach { chunk ->
                                val parts = chunk.split(",")
                                if (parts.size >= 2) {
                                    val lon = parts[0].toDoubleOrNull()
                                    val lat = parts[1].toDoubleOrNull()
                                    if (lon != null && lat != null) points.add(Point(lat, lon, name))
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> if (t == "wpt" || t == "trkpt" || t == "Placemark") {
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
                KoveLog.add("route", "$fileName no tenía puntos (wpt/trkpt/coordinates)")
            }
            points
        } catch (e: Exception) {
            KoveLog.add("route", "analizar $fileName falló: ${e.message}")
            emptyList()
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
            appendLine(
                """<wpt lat="${p.lat}" lon="${p.lon}"><name>${
                    p.name.escapeXml()
                }</name></wpt>""",
            )
        }
        appendLine("""<trk><name>KoveNav</name><trkseg>""")
        points.forEach { p ->
            appendLine("""<trkpt lat="${p.lat}" lon="${p.lon}"><name>${p.name.escapeXml()}</name></trkpt>""")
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
            Point(lat, lon, name)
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

    /** Reads a picked content uri into route waypoints, with coordinates registered. */
    fun importToRoute(context: Context, uri: Uri, current: List<Prediction>): List<Prediction> {
        val name = uri.lastPathSegment ?: "ruta"
        val text = try {
            context.contentResolver.openInputStream(uri)?.use { it.readToString() }
        } catch (e: Exception) {
            KoveLog.add("route", "abrir $name falló: ${e.message}")
            null
        } ?: return current
        val pts = simplify(parse(text, name))
        if (pts.isEmpty()) return current
        pts.forEachIndexed { i, p ->
            val placeId = "import:$name:$i"
            RouteStore.rememberCoord(placeId, p.lat, p.lon)
        }
        // The imported line is the road, so it is published as the envelope: the phone overlay,
        // the TFT paint and the framing (`MapCentre.frameOf`, 5 % margin) read the same points.
        OsmRoute.publish(pts.map { LatLng(it.lat, it.lon) }, "ruta importada de $name")
        val added = pts.mapIndexed { i, p ->
            Prediction(
                placeId = "import:$name:$i",
                primary = p.name.ifEmpty { "${name} · ${i + 1}" },
                secondary = "%.5f, %.5f".format(p.lat, p.lon),
            )
        }
        KoveLog.add("route", "$name importada: ${added.size} waypoint(s)")
        return current + added
    }

    private fun java.io.InputStream.readToString(): String =
        readBytes().toString(Charsets.UTF_8)
}
