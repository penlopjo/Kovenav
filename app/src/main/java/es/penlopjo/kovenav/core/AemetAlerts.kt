package es.penlopjo.kovenav.core

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Avisos de AEMET (Todo Fase D, D2): la regla **pura**, para que la prueba JVM camine el mismo
 * código que la app. AEMET publica los avisos vigentes como GeoJSON por provincias/costas
 * (`https://www.aemet.es/es/eltiempo/prediccion/avisos` enlaza un `.tar.gz` con un fichero por
 * fenómeno y ventana horaria, **sin clave**); cada feature lleva el polígono de la zona y sus
 * propiedades con sufijo de fenómeno (`Sev_COCO`, `Onset_VIENTO`, …).
 *
 * Las reglas de aquí:
 *
 * - [parse]: el FeatureCollection → [Aviso] (uno por fenómeno; sin geometría o sin onset no hay
 *   aviso que pintar; texto malformed → lista vacía, receta D: sin reintentos y sin inventar).
 * - [severityOf]: el nivel se juzga por la **palabra** (`Amarillo`/`Naranja`/`Rojo`), porque el
 *   `Nivel_*` de AEMET es un código interno (un amarillo llega como 3).
 * - [active]: sólo lo que solapa la ventana `[ahora, ahora + horizon]`.
 * - [dedupe]: el mismo aviso repite en los ficheros horarios consecutivos; una vez por `code`.
 * - [pointInPolys] / [alertsForRoute]: el aviso pisa la ruta si alguno de sus puntos cae dentro
 *   de sus polígonos (ray casting, con huecos).
 * - [lineFor]: la palabra del rider — el resumen propio de AEMET (`Resum_*`) si existe, y si no,
 *   «Aviso amarillo por viento en Girona» — más «· hasta HH:mm».
 *
 * El fetch (descubrir el `.tar.gz`, descomprimir, repetir por fichero) y el cuándo (TTL, a
 * demanda) viven en el watcher, como en [WeatherClient]/[WeatherWatcher].
 */
object AemetAlerts {

    /** Cuánto mirar por delante por defecto: 24 h. El watcher puede acotarlo a la ventana de la ruta. */
    const val HORIZON_MS: Long = 24L * 3600_000

    /** Un aviso: fenómeno, nivel, zona, ventana horaria y los polígonos que lo cubren. */
    data class Aviso(
        val code: String,
        val phenomenon: String,
        val severity: Int,
        val severityLabel: String,
        val zone: String,
        val province: String,
        val onsetMs: Long,
        val expireMs: Long,
        val description: String,
        val summary: String,
        val polys: List<Poly>,
    )

    /** Un polígono: el anillo exterior primero y los huecos después; cada anillo es una lista de
     *  `[lng, lat]` — el orden de GeoJSON, longitude primero, el contrario de toda API de mapa
     *  de esta app (la misma trampa que documenta [OsmRoute.geoJson]). */
    data class Poly(val rings: List<List<DoubleArray>>)

    private val LEVELS = mapOf("rojo" to 3, "naranja" to 2, "amarillo" to 1)

    /** 3 rojo, 2 naranja, 1 amarillo, 0 desconocido. Verde o vacío no es aviso que se pinte. */
    fun severityOf(label: String?): Int = LEVELS[label?.trim()?.lowercase()] ?: 0

    /** Código de fenómeno → la palabra del rider. Los códigos que no se conocen llegan tal cual
     *  en minúsculas: mejor un código sin traducir que una traducción inventada. */
    private val PHENOMENA = mapOf(
        "coco" to "costeros",
        "viento" to "viento",
        "lluvia" to "lluvia",
        "nieve" to "nieve",
        "tormenta" to "tormenta",
        "temperatura" to "temperatura",
        "niebla" to "niebla",
    )

    fun phenomenonWord(code: String): String = PHENOMENA[code.lowercase()] ?: code.lowercase()

    private val PHEN_KEY = Regex("""^(Sev|Onset|Expire|Des|Code|Resum)_(\w+)$""")
    private val HHMM = DateTimeFormatter.ofPattern("HH:mm")

    /** Lee un FeatureCollection de AEMET. Un feature puede llevar varios fenómenos
     *  (`Sev_COCO` y `Sev_VIENTO` a la vez): cada sufijo es un [Aviso] propio con la misma
     *  geometría. Sin geometría o sin onset, el aviso no se puede pintar ni juzgar: se descarta. */
    fun parse(text: String): List<Aviso> {
        val root = JsonSmall.parse(text) ?: return emptyList()
        val features = (root as? Json.Obj)?.a("features") ?: return emptyList()
        val out = ArrayList<Aviso>()
        for (f in features) {
            val fo = f as? Json.Obj ?: continue
            val polys = polysOf(fo.o("geometry"))
            if (polys.isEmpty()) continue
            val props = fo.o("properties") as? Json.Obj ?: continue
            val byPhen = HashMap<String, MutableMap<String, Json>>()
            for ((key, value) in props.v) {
                val m = PHEN_KEY.matchEntire(key) ?: continue
                byPhen.getOrPut(m.groupValues[2]) { HashMap<String, Json>() }[m.groupValues[1]] = value
            }
            for ((phen, fields) in byPhen) {
                val onset = epochMs((fields["Onset"] as? Json.Str)?.v)
                if (onset <= 0L) continue
                val sevLabel = (fields["Sev"] as? Json.Str)?.v.orEmpty()
                out.add(
                    Aviso(
                        code = (fields["Code"] as? Json.Str)?.v.orEmpty(),
                        phenomenon = phen,
                        severity = severityOf(sevLabel),
                        severityLabel = sevLabel,
                        zone = props.s("Nombre_zona"),
                        province = props.s("Provincia"),
                        onsetMs = onset,
                        expireMs = epochMs((fields["Expire"] as? Json.Str)?.v),
                        description = (fields["Des"] as? Json.Str)?.v.orEmpty(),
                        summary = (fields["Resum"] as? Json.Str)?.v.orEmpty(),
                        polys = polys,
                    ),
                )
            }
        }
        return out
    }

    /** `Polygon` trae sus anillos; `MultiPolygon`, sus polígonos. Cualquier otro tipo (un
     *  `Point` suelto, por ejemplo) no es una zona que pise la ruta: lista vacía. */
    private fun polysOf(geometry: Json?): List<Poly> {
        val g = geometry as? Json.Obj ?: return emptyList()
        return when (g.s("type")) {
            "Polygon" -> listOf(Poly(g.a("coordinates").map { ringOf(it) }))
            "MultiPolygon" -> g.a("coordinates").map { polyJson ->
                Poly((polyJson as? Json.Arr)?.v?.map { ringOf(it) } ?: emptyList())
            }
            else -> emptyList()
        }.filter { it.rings.isNotEmpty() && it.rings.all { r -> r.size >= 3 } }
    }

    private fun ringOf(j: Json): List<DoubleArray> =
        (j as? Json.Arr)?.v?.mapNotNull { pair ->
            val nums = (pair as? Json.Arr)?.nums() ?: return@mapNotNull null
            if (nums.size < 2) null else doubleArrayOf(nums[0], nums[1])
        } ?: emptyList()

    private fun epochMs(iso: String?): Long =
        runCatching { OffsetDateTime.parse(iso ?: "").toInstant().toEpochMilli() }.getOrDefault(0L)

    /** Sólo lo que solapa `[nowMs, nowMs + horizonMs]`: lo que ya expiró no se pinta, lo que
     *  empieza mañana tampoco. */
    fun active(alerts: List<Aviso>, nowMs: Long, horizonMs: Long = HORIZON_MS): List<Aviso> =
        alerts.filter { it.onsetMs <= nowMs + horizonMs && it.expireMs >= nowMs }

    /** El mismo aviso repite en los ficheros horarios consecutivos del `.tar.gz`: una vez por
     *  `code`, quedándose con la primera aparición (todas llevan la misma ventana). */
    fun dedupe(alerts: List<Aviso>): List<Aviso> {
        val seen = HashSet<String>()
        return alerts.filter { seen.add(it.code) }
    }

    /** El aviso pisa la ruta si alguno de sus puntos cae dentro de alguno de sus polígonos.
     *  [samples] son `[lng, lat]` (el orden de GeoJSON): la misma proyección que siempre. */
    fun alertsForRoute(alerts: List<Aviso>, samples: List<DoubleArray>): List<Aviso> =
        alerts.filter { a -> samples.any { s -> s.size >= 2 && pointInPolys(s[0], s[1], a.polys) } }

    /** Ray casting estándar, con huecos: dentro del anillo exterior y fuera de todos los huecos. */
    fun pointInPolys(lng: Double, lat: Double, polys: List<Poly>): Boolean =
        polys.any { poly ->
            pointInRing(lng, lat, poly.rings.first()) &&
                poly.rings.drop(1).none { pointInRing(lng, lat, it) }
        }

    private fun pointInRing(lng: Double, lat: Double, ring: List<DoubleArray>): Boolean {
        if (ring.size < 3) return false
        var inside = false
        var j = ring.size - 1
        for (i in ring.indices) {
            val xi = ring[i][0]; val yi = ring[i][1]
            val xj = ring[j][0]; val yj = ring[j][1]
            if ((yi > lat) != (yj > lat) && lng < (xj - xi) * (lat - yi) / (yj - yi) + xi) {
                inside = !inside
            }
            j = i
        }
        return inside
    }

    /** Rojo primero, luego naranja y amarillo; a igual nivel, el que antes empieza. */
    fun worstFirst(alerts: List<Aviso>): List<Aviso> =
        alerts.sortedWith(compareByDescending<Aviso> { it.severity }.thenBy { it.onsetMs })

    /** La línea del rider: el resumen propio de AEMET («Aviso de costeros de nivel amarillo.
     *  Costa - Ampurdán») si existe, y si no, el construido con las palabras de [phenomenonWord];
     *  siempre con «· hasta HH:mm» (la hora de expiración, en la zona del teléfono). */
    fun lineFor(a: Aviso): String {
        val base = a.summary.ifBlank {
            "Aviso ${a.severityLabel.lowercase()} por ${phenomenonWord(a.phenomenon)}" +
                (a.province.ifBlank { "" }.let { if (it.isEmpty()) "" else " en $it" })
        }
        val until = if (a.expireMs > 0L) {
            " · hasta " + Instant.ofEpochMilli(a.expireMs).atZone(ZoneId.systemDefault())
                .format(HHMM)
        } else {
            ""
        }
        return base + until
    }

    /** La línea de la carta del rider (norma dura 3: una mesa, dos superficies): el aviso peor
     *  primero más el recuento de los demás, o `null` si no hay ninguno activo que pise la ruta.
     *  La pintan la carta del móvil (`PhoneRouteCard`) y la TFT (`TftPanelSig`/`renderAemet`), así
     *  que las dos superficies no pueden derivar. */
    fun cardLine(alerts: List<Aviso>): String? {
        val worst = worstFirst(alerts).firstOrNull() ?: return null
        val extra = alerts.size - 1
        return lineFor(worst) + if (extra > 0) " · y $extra más" else ""
    }
}