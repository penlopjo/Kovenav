package es.penlopjo.kovenav.core

import java.net.URLDecoder

/**
 * Todo T1.1: lo que un enlace o un texto compartido desde otra app (WhatsApp, Drive, Google
 * Maps, el gestor de ficheros) resuelve. **Puro** — sin Android — porque la regla de qué es un
 * enlace se camina en JVM ([SharedLinkTest]) con URLs reales de ejemplo.
 *
 * Los **ficheros** (GPX/KML/GeoJSON) no pasan por aquí: llegan como `content:` /
 * `EXTRA_STREAM` y los lee la actividad (`ShareImportActivity`); **nunca** se pasa una URL a
 * [GpxKml.parse] (la URL no es el fichero).
 *
 * Los enlaces cortos (`maps.app.goo.gl`, `goo.gl`) se devuelven como [Target.Short]: seguir la
 * redirección toca la red y vive en la actividad (fuera del hilo principal, solo `https`, solo
 * hosts de Google, con tope de saltos); el URL final se vuelve a pasar por [parse].
 */
object SharedLink {

    /** Lo que un enlace o un texto compartido resuelve. */
    sealed interface Target {
        /** Un par de coordenadas, con la etiqueta que trajera el origen (opcional). */
        data class Coord(val lat: Double, val lng: Double, val label: String?) : Target

        /** Enlace corto: la actividad sigue la redirección y vuelve a [parse] el URL final. */
        data class Short(val url: String) : Target

        /** Texto sin coordenadas: se busca con `PlacesSearch.predictions` y deja elegir. */
        data class Text(val query: String) : Target
    }

    /** Un número de coordenada: signo opcional, dígitos y decimales con **punto** (la forma de
     *  las URLs; el texto suelto con coma decimal sería ambiguo con el separador). */
    private const val NUM = "[-+]?\\d+(?:\\.\\d+)?"

    /** `@lat,lng` (el centro que muestra el mapa) y `@lat,lng,zm`. */
    private val AT_RE = Regex("/@($NUM),($NUM)")

    /** `!3dlat!4dlng` (la forma antigua de los URLs de Maps). */
    private val THREE_FOUR_RE = Regex("!3d($NUM)!4d($NUM)")

    /** `q=`, `query=` y `destination=`: coordenadas o texto. */
    private fun paramValue(url: String, names: List<String>): String? {
        for (name in names) {
            val re = Regex("[?&]$name=([^&]*)")
            val m = re.find(url) ?: continue
            return m.groupValues[1]
        }
        return null
    }

    /** El par de coordenadas de un valor de parámetro, o null si no lo es. */
    private fun coordOf(value: String): Pair<Double, Double>? {
        val m = COORD_IN_RE.find(value.replace('+', ' ')) ?: return null
        val lat = m.groupValues[1].toDoubleOrNull() ?: return null
        val lng = m.groupValues[2].toDoubleOrNull() ?: return null
        return if (validCoord(lat, lng)) lat to lng else null
    }

    private val COORD_IN_RE = Regex("($NUM)\\s*,\\s*($NUM)")

    /** **Los rangos de lat/lng** (la validación que pide el Todo): fuera de ellos el punto no
     *  existe en la Tierra y no se publica. */
    fun validCoord(lat: Double, lng: Double): Boolean =
        lat in -90.0..90.0 && lng in -180.0..180.0

    /** Los hosts de enlaces cortos de Maps (el salto de redirección los sigue la actividad). */
    fun isShortLink(url: String): Boolean {
        val host = hostOf(url) ?: return false
        return host == "maps.app.goo.gl" || host == "goo.gl"
    }

    private fun hostOf(url: String): String? =
        Regex("https?://([^/]+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)
            ?.substringBefore(':')?.lowercase()

    /** Reconoce un URL compartido: `geo:`, URLs de Maps (`@lat,lng`, `!3d..!4d..`, `q=`,
     *  `query=`, `destination=`), enlaces cortos. **null** si no es un enlace conocido (una URL
     *  que no sea de Maps no se adivina). */
    fun parse(url: String?): Target? {
        val u = url?.trim() ?: return null
        if (u.isEmpty()) return null

        // 1. geo:lat,lng?q=etiqueta — y geo:0,0?q=texto es una búsqueda, no un punto.
        if (u.startsWith("geo:", ignoreCase = true)) return parseGeo(u)

        // 2. Enlace corto: la redirección la sigue la actividad, fuera del hilo principal.
        if (isShortLink(u)) return Target.Short(u)

        // 3. URLs de Maps: el centro @, luego !3d/!4d, luego destination=, luego q=/query=.
        AT_RE.find(u)?.let {
            val lat = it.groupValues[1].toDoubleOrNull() ?: return@let
            val lng = it.groupValues[2].toDoubleOrNull() ?: return@let
            if (validCoord(lat, lng)) return Target.Coord(lat, lng, placeLabel(u))
        }
        THREE_FOUR_RE.find(u)?.let {
            val lat = it.groupValues[1].toDoubleOrNull() ?: return@let
            val lng = it.groupValues[2].toDoubleOrNull() ?: return@let
            if (validCoord(lat, lng)) return Target.Coord(lat, lng, placeLabel(u))
        }
        for (names in listOf(listOf("destination"), listOf("q", "query"))) {
            val value = paramValue(u, names) ?: continue
            // Si el valor es coordenadas, el punto es el valor: no hay etiqueta que poner.
            coordOf(value)?.let { return Target.Coord(it.first, it.second, null) }
            // destination= y q=/query= también llevan texto (la API de directions acepta
            // destinos por nombre): el texto es una búsqueda, no se adivina.
            val text = decode(value).trim()
            if (text.isNotEmpty()) return Target.Text(text)
        }
        return null
    }

    /** `geo:` con y sin etiqueta; `geo:0,0?q=texto` es búsqueda. */
    private fun parseGeo(u: String): Target? {
        val body = u.substring(4) // ya se sabe que empieza por `geo:`
        val qmark = body.indexOf('?')
        val coordsPart = if (qmark >= 0) body.substring(0, qmark) else body
        val queryPart = if (qmark >= 0) body.substring(qmark + 1) else ""
        val coord = coordOf(coordsPart)
        // El query de un geo: ya es una query string (`?q=Etiqueta`): se busca `?q=`/`?query=`
        // sobre `?` + queryPart.
        val label = paramValue("?$queryPart", listOf("q", "query"))?.let { decode(it).trim() }
            ?.ifEmpty { null }
        if (coord == null) {
            // geo:0,0?q=texto (búsqueda) o geo: sin coordenadas: el texto, si lo hay.
            return label?.let { Target.Text(it) }
        }
        if (coord.first == 0.0 && coord.second == 0.0 && label != null) return Target.Text(label)
        return Target.Coord(coord.first, coord.second, label)
    }

    /** La etiqueta de un URL de Maps: el segmento después de `/place/` (`Casa+Rural` →
     *  `Casa Rural`), o null si no la trae. */
    private fun placeLabel(url: String): String? {
        val m = Regex("/place/([^/@]+)").find(url) ?: return null
        val label = decode(m.groupValues[1]).trim()
        return label.ifEmpty { null }
    }

    /** `+` por espacio y `%xx` decodificado; si venía roto, el texto tal cual. */
    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    /** Texto suelto compartido (`ACTION_SEND`): si el texto **es un enlace** (el rider lo pega
     *  a mano), manda la regla del enlace ([parse]); si no, un par de coordenadas al inicio es un
     *  punto ([Target.Coord]) y cualquier otro texto es una búsqueda ([Target.Text]). Nunca
     *  null: un texto sin reconocer es una búsqueda, no un error. */
    fun fromText(text: String?): Target {
        val t = text?.trim().orEmpty()
        if (t.startsWith("http://", ignoreCase = true) || t.startsWith("https://", ignoreCase = true) ||
            t.startsWith("geo:", ignoreCase = true)
        ) {
            return parse(t) ?: Target.Text(t)
        }
        val m = COORD_IN_RE.find(t)
        if (m != null) {
            val lat = m.groupValues[1].toDoubleOrNull()
            val lng = m.groupValues[2].toDoubleOrNull()
            if (lat != null && lng != null && validCoord(lat, lng)) {
                return Target.Coord(lat, lng, null)
            }
        }
        return Target.Text(t)
    }
}