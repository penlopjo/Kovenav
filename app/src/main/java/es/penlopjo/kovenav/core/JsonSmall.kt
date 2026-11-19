package es.penlopjo.kovenav.core

/**
 * A JSON value tree, small enough to parse on the JVM.
 *
 * `org.json` is the Android parser the app already uses (`RouteStore`, `RadarStore`,
 * `KoveProtocol`), and it is **not** on the unit test classpath, so a reply that has to be
 * proved by a JVM test (the OSM router answer, `core/OsmSteps`) needs a parser of its own.
 * This one is the whole JSON the router answers: objects, arrays, strings, numbers, booleans
 * and `null`. No streams, no custom serializers, no `optString` default games.
 *
 * The parser is **strict and returns null on a malformed input**: a router that answers an
 * HTML error page (the public OSRM servers do, under load) is not a route, and a parser that
 * guesses a route out of an HTML page paints a road that does not exist. The caller logs the
 * null and keeps the route the rider has.
 */
sealed class Json {

    object Nul : Json()

    data class Bool(val v: Boolean) : Json()

    data class Num(val v: Double) : Json()

    data class Str(val v: String) : Json()

    /** `[lon, lat]` of a maneuver location, GeoJSON coordinate, etc. The GeoJSON/OSRM order is
     *  longitude first, which is the order every OSM decoder in this app has to read. */
    data class Arr(val v: List<Json>) : Json() {
        fun at(i: Int) = v.getOrNull(i)

        fun pair(): Pair<Double, Double>? {
            if (v.size < 2) return null
            val a = (v[0] as? Num)?.v ?: return null
            val b = (v[1] as? Num)?.v ?: return null
            return a to b
        }

        /** The numbers of the array, as doubles: `z/x/y` keys, the corridor of a route, the
         *  steps of a sweep. Non-numbers are skipped, so a mixed array answers its numbers. */
        fun nums(): List<Double> = v.mapNotNull { (it as? Num)?.v }
    }

    /** The accessors live **on the object**, not on the sealed base: `Json` has no map to index,
     *  and an accessor on the base is a file that does not compile. A missing key answers the
     *  router's own default (`""`, 0, 0.0), so a reply that omits `ref` is read as a road with
     *  no number on the sign, not as a broken reply. */
    data class Obj(val v: Map<String, Json>) : Json() {

        /** `""` when the key is missing or is not a string: the router answers `ref` and
         *  `destinations` as empty strings, and the instruction builder treats both the same. */
        fun s(k: String): String = (v[k] as? Str)?.v ?: ""

        /** 0 when missing. The router's `distance`/`duration` are meters and seconds. */
        fun i(k: String): Int = (v[k] as? Num)?.v?.toInt() ?: 0

        fun d(k: String): Double = (v[k] as? Num)?.v ?: 0.0

        fun o(k: String): Json? = v[k]

        fun a(k: String): List<Json> = (v[k] as? Arr)?.v ?: emptyList()

        /** `null` when the index is out of range: `[1,2]` has no third element, and a reader
         *  that guesses 0 there invents a coordinate. */
        fun at(i: Int): Json? = v.values.drop(i).firstOrNull()
    }
}

/** Recursive descent reader of one JSON document. */
object JsonSmall {

    /** The nesting the reader is allowed. A reply of a proxy under load can be a deep stack of
     *  brackets, and recursion without a limit is a crash of the app in the field. The deepest
     *  real router reply (`routes` → `legs` → `steps` → `maneuver` → `location`) is 5 levels, so
     *  40 is the door that says "this is not a router reply" and keeps the process alive. */
    const val MAX_DEPTH = 40

    fun parse(text: String): Json? {
        val r = Reader(text)
        val v = r.value() ?: return null
        r.ws()
        // Trailing text after the document is a router that answered two documents, an HTML
        // page glued to JSON, or a chunked body that ended early.
        if (r.i != text.length) return null
        return v
    }

    private class Reader(val s: String) {
        var i = 0
        private var depth = 0

        fun ws() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        fun value(): Json? {
            ws()
            if (i >= s.length) return null
            return when (s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> Json.Str(str() ?: return null)
                't' -> if (word("true")) Json.Bool(true) else null
                'f' -> if (word("false")) Json.Bool(false) else null
                'n' -> if (word("null")) Json.Nul else null
                else -> num()
            }
        }

        private fun word(w: String): Boolean {
            if (!s.startsWith(w, i)) return false
            i += w.length
            return true
        }

        /** `null` when the string is broken: unterminated, or a raw control char inside. JSON
         *  forbids both, and a name read out of a broken string is a road name the rider is told
         *  to turn onto. */
        private fun str(): String? {
            i++ // the opening quote
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i]
                if (c == '"') {
                    i++
                    return sb.toString()
                }
                if (c < ' ') return null        // a raw tab/newline inside a string
                if (c == '\\') {
                    i++
                    if (i >= s.length) return sb.toString()
                    val e = s[i]
                    i++
                    when (e) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> sb.append('\r')
                        'b' -> sb.append('\u0008')
                        'f' -> sb.append('\u000C')
                        'u' -> {
                            // The router escapes road names as `\uXXXX`; 4 hex digits, the char.
                            val hex = s.substring(i, (i + 4).coerceAtMost(s.length))
                            i += hex.length
                            val code = hex.toIntOrNull(16)
                            if (code != null) sb.append(code.toChar())
                        }
                        else -> sb.append(e)
                    }
                    continue
                }
                sb.append(c)
                i++
            }
            // Unterminated string: the document is broken.
            return null
        }

        private fun num(): Json? {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '-' || s[i] == '+' || s[i] == '.' ||
                    s[i] == 'e' || s[i] == 'E')) i++
            val t = s.substring(start, i)
            val v = t.toDoubleOrNull() ?: return null
            return Json.Num(v)
        }

        private fun obj(): Json? {
            if (depth >= MAX_DEPTH) return null
            depth++
            try {
                i++ // {
                val out = LinkedHashMap<String, Json>()
                ws()
                if (i < s.length && s[i] == '}') {
                    i++
                    return Json.Obj(out)
                }
                while (true) {
                    ws()
                    if (i >= s.length || s[i] != '"') return null
                    val k = str() ?: return null
                    ws()
                    if (i >= s.length || s[i] != ':') return null
                    i++
                    val v = value() ?: return null
                    out[k] = v
                    ws()
                    if (i >= s.length) return null
                    if (s[i] == ',') {
                        i++
                        continue
                    }
                    if (s[i] == '}') {
                        i++
                        return Json.Obj(out)
                    }
                    return null
                }
            } finally {
                depth--
            }
        }

        private fun arr(): Json? {
            if (depth >= MAX_DEPTH) return null
            depth++
            try {
                i++ // [
                val out = ArrayList<Json>()
                ws()
                if (i < s.length && s[i] == ']') {
                    i++
                    return Json.Arr(out)
                }
                while (true) {
                    val v = value() ?: return null
                    out.add(v)
                    ws()
                    if (i >= s.length) return null
                    if (s[i] == ',') {
                        i++
                        continue
                    }
                    if (s[i] == ']') {
                        i++
                        return Json.Arr(out)
                    }
                    return null
                }
            } finally {
                depth--
            }
        }
    }
}
