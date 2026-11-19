package es.penlopjo.kovenav.core

import android.content.Context
import android.net.Uri
import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.ui.Prediction
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

/**
 * Imports touring routes into KoveNav: GPX (`wpt`, `trkpt`) and KML (`Placemark` point
 * and `LineString`/`Polygon` coordinate lists). The imported points become route
 * waypoints, and their coordinates are registered in [RouteStore] so the TFT panel
 * draws the line the same second the file is picked — no Places call needed, the file
 * already has the coordinates.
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
