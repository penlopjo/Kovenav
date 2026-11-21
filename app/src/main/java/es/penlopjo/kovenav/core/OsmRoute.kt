package es.penlopjo.kovenav.core

import com.google.android.gms.maps.model.LatLng

/**
 * Routes planned **outside** Google, in the formats the OSM routers answer, decoded into
 * points the app already paints.
 *
 * A rider touring on bike paths and `caminos` gets them from an OSM router (OSRM, Valhalla,
 * GraphHopper): the reply is an **encoded polyline** (`geometry=polyline` is precision 5,
 * `polyline6` is precision 6), a **GeoJSON** `LineString`, or a GPX/KML file. Those roads are
 * not in Google's routing graph, so the Navigation SDK cannot guide them, but the paint side is
 * ours: [KoveState.routeEnvelope] is drawn by [es.penlopjo.kovenav.mirror.TftRoutePaint] on the
 * Kove screen (with the phone asleep, the app paints its own frame) and by
 * [es.penlopjo.kovenav.mirror.MapRouteOverlay] on the phone, framed by [MapCentre.frameOf] with
 * the 5 % margin — the points **are** the road, not the straight line between stops.
 *
 * The decoders are pure: no Android, no network, no JSON library. The unit test
 * (`OsmRouteTest`) checks them against strings a reference encoder produced, so a router reply
 * that arrives in the field is decoded by the same code the test proved.
 */
object OsmRoute {

    /** Decodes Google's **encrypted polyline** (the format OSRM, Valhalla and GraphHopper answer
     *  with). Signed deltas, 5 bits per char, `+63`, the low bit is the sign. `precision` is 5 for
     *  `geometry=polyline` and 6 for `polyline6`; answering 6 digits with 5 gives the route at
     *  1/10 of its size, which the rider reads as a map with no road. */
    /** The signed deltas the encoded string carries: lat delta, lng delta, lat delta… The
     *  **decoder is this one function**, so the unit test that prints the deltas reads the same
     *  code the app uses (a decoder that drifts from the test is the bug that puts a route in the
     *  wrong country). */
    internal fun deltasOf(s: String): List<Int> {
        val out = ArrayList<Int>()
        var i = 0
        while (i < s.length) {
            var r = 0
            var shift = 0
            while (i < s.length) {
                val b = s[i].toInt() - 63
                i++
                r = r or ((b and 0x1F) shl shift)
                shift += 5
                if ((b and 0x20) == 0) break
            }
            out.add(if ((r and 1) != 0) (r shr 1).inv() else (r shr 1))
        }
        return out
    }

    /** The **encoder** of the same format: `encode` writes the deltas that `polyline` reads, so
     *  a route the app plans (an OSM road, a shared GPX) can be sent as a polyline string, and a
     *  test can build a shape without hard-coding one (a fixture that is typed is a fixture that
     *  goes stale). */
    fun encode(pts: List<Pair<Double, Double>>, precision: Int = 6): String {
        val f = Math.pow(10.0, precision.toDouble())
        val sb = StringBuilder()
        var prevLat = 0L
        var prevLng = 0L
        for ((lat, lng) in pts) {
            val dLat = Math.round(lat * f) - prevLat
            val dLng = Math.round(lng * f) - prevLng
            prevLat = Math.round(lat * f)
            prevLng = Math.round(lng * f)
            listOf(dLat, dLng).forEach { d ->
                val v = (if (d < 0) -(d + 1) * 2 + 1 else d * 2).toInt()    // zigzag: sign in the low bit
                var n = v
                // The continuation bit is bit 5 (0x20): a char with it set means "the delta
                // continues in the next char". Writing the 5 bits alone makes the decoder stop at
                // the first char and read every delta as 0, which paints a route at (0,0).
                while (n >= 0x20) { sb.append((63 + 0x20 + (n and 0x1F)).toChar()); n = n shr 5 }
                sb.append((63 + n).toChar())
            }
        }
        return sb.toString()
    }

    fun polyline(s: String, precision: Int = 5): List<LatLng> {
        val d = deltasOf(s)
        val f = Math.pow(10.0, precision.toDouble())
        val out = ArrayList<LatLng>()
        var lat = 0L
        var lng = 0L
        var i = 0
        while (i + 1 < d.size) {
            lat += d[i]
            lng += d[i + 1]
            i += 2
            out.add(LatLng(lat / f, lng / f))
        }
        return out
    }

    /** GeoJSON `LineString` / `MultiLineString` / `Feature`: coordinates are `[lon, lat]` (the
     *  GeoJSON order is longitude first, the opposite of every map API in this app), and a
     *  third number (altitude) is allowed. The pairs are taken **in the order they appear**, so
     *  the route keeps its direction; a `MultiPolygon` answers its rings in order, which is a
     *  fence, not a route, and the rider imports the line, not the fence. */
    fun geoJson(text: String): List<LatLng> {
        val out = ArrayList<LatLng>()
        val pair = Regex("""\[\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)\s*(?:,\s*(-?\d+(?:\.\d+)?))?\s*]""")
        for (m in pair.findAll(text)) {
            val lon = m.groupValues[1].toDoubleOrNull() ?: continue
            val lat = m.groupValues[2].toDoubleOrNull() ?: continue
            out.add(LatLng(lat, lon))
        }
        return out
    }

    /** The format is picked by the text, not by the file name: a router writes `.json` for a
     *  GeoJSON, `.txt` for a polyline, and the file a rider hands over can be either. **A polyline
     *  string can start with `{`** (the encoded deltas of a route heading north-east start that
     *  way), so the first char is not the format: GeoJSON is recognized by the words it always
     *  carries (`"type"`, `"coordinates"`), XML by its tags, and everything else is a polyline.
     *  XML is the GPX/KML door ([GpxKml.parse]): the XML reader needs Android, so the JVM test
     *  never walks that branch. */
    fun decode(text: String, fileName: String, precision: Int = 5): List<LatLng> {
        val t = text.trim()
        if (t.isEmpty()) {
            KoveLog.add("route", "$fileName estaba vacía: no hay ruta que pintar")
            return emptyList()
        }
        if (t.contains("\"type\"") && t.contains("\"coordinates\"")) return geoJson(t)
        if (t.startsWith("<")) {
            KoveLog.add("route", "$fileName es XML (GPX/KML): la puerta de importación lo lee por su lado")
            return emptyList()
        }
        // A polyline string has no spaces and no braces. A `polyline6` file is named, so the
        // precision comes from the name when the name says it.
        val p = if (fileName.contains("polyline6") || fileName.endsWith("6")) 6 else precision
        val pts = polyline(t, p)
        if (pts.isEmpty()) KoveLog.add("route", "$fileName no era una polyline: no hay ruta que pintar")
        return pts
    }

    /** Ordered `(lat, lng)` pairs for the phone overlay and the GPX writer, which take pairs, not
     *  `LatLng` ([RouteStore.pointsOf] answers the same shape). */
    fun points(pts: List<LatLng>): List<Pair<Double, Double>> =
        pts.map { it.latitude to it.longitude }

    /** Publish an imported route as the road to paint, and ask the framing: the points of a
     *  router reply **are** the road, so the frame takes the 5 % margin
     *  ([MapRouteOverlay.frameNow]). The counter is a press, so two imports frame twice.
     *
     *  `NavCoordinator` clears the envelope when the route changes; an imported OSM route is
     *  published **after** that, and a Google probe that answers later owns the envelope again
     *  (the SDK road wins on the map, because it is the road the rider is guided on).
     */
    fun publish(pts: List<LatLng>, reason: String) {
        if (pts.isEmpty()) return
        KoveState.routeEnvelope.value = pts
        KoveState.requestRoutesFrame(reason)
    }
}
