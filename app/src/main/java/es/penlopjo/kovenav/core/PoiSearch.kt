package es.penlopjo.kovenav.core

import kotlin.math.asinh
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.tan

/**
 * Todo Fase D, D3 — **Búsqueda de POI offline en la carta OSM** (parte pura, testeable en JVM).
 *
 * El rider pide «gasolineras / comida / alojamiento cerca» y la respuesta sale del `.map` de
 * Mapsforge que ya tiene descargado (Todo T4.1), **sin cobertura**: los POI llegan de
 * `MapDataStore.readPoiData(Tile)` como `PointOfInterest` (posición + tags OSM), y aquí viven las
 * reglas que deciden **qué** es un POI de las tres categorías, **cuáles** caen en el radio, en
 * qué orden y con qué línea — la misma mesa que pintan la carta del teléfono y (más adelante) la
 * TFT (norma dura 3), y que el watcher (`PoiWatcher`) cablea con los tiles y el fichero.
 *
 * Las categorías son las tres que pide el rider (DMD2: gasolina / comida / alojamiento), mapeadas
 * desde los **tags OSM** crudos (`amenity=fuel`, `amenity=restaurant`…, `tourism=hotel`): el
 * mapeo vive aquí y no en el watcher, así que las pruebas JVM caminan el mismo código que la app
 * (la misma regla que [GpxKml]: lo puro en `core/`, el cableado de Android aparte).
 */
object PoiSearch {

    /** Las tres categorías del rider: la palabra que lee y el glifo de la teja/carta. */
    enum class Cat(val label: String, val glyph: String) {
        FUEL("Gasolinera", "⛽"),
        FOOD("Comida", "🍴"),
        LODGING("Alojamiento", "🏨"),
    }

    /** Un POI crudo tal cual llega de Mapsforge: posición y tags OSM como pares `k`→`v`. */
    data class Raw(val lat: Double, val lng: Double, val name: String, val tags: List<Pair<String, String>>)

    /** Un POI encontrado: categoría, nombre, posición y distancia en metres desde el rider. */
    data class Found(val cat: Cat, val name: String, val lat: Double, val lng: Double, val meters: Double)

    /** Un tile del mapa deslizante: el cableado lo convierte en `org.mapsforge.core.model.Tile`. */
    data class TileBox(val x: Int, val y: Int, val zoom: Int)

    private val FUEL = setOf("fuel")
    private val FOOD = setOf(
        "restaurant", "fast_food", "cafe", "food_court", "bar", "pub", "biergarten", "ice_cream",
    )
    private val LODGING = setOf("hotel", "motel", "hostel", "guest_house", "chalet")

    /** El radio por defecto de la búsqueda: 5 km (una gasolinera a 5 km de una ruta de moto se
     *  desvía; más allá, el rider ya pregunta por la siguiente etapa). */
    const val RADIUS_M = 5000.0

    /** El zoom de lectura de POI: 14 es el nivel de calle de Mapsforge, donde los POI ya tienen
     *  nombre y tipo (en 12 la densidad miente y en 16 se pierde la mitad de la zona). */
    const val ZOOM = 14

    /** Cuántos POI como máximo pinta la carta: una lista de 200 gasolineras no se lee en la moto. */
    const val MAX_RESULTS = 20

    /** Cuántos tiles como máximo lee un disparo: un radio grande no puede pedir 400 tiles. */
    const val MAX_TILES = 64

    /**
     * La categoría de un POI por sus tags OSM, o `null` si no es de las tres. El orden es
     * FUEL > FOOD > LODGING: un POI con tags de varias (un bar con habitaciones) queda en la
     * primera que casa, como en la carta de DMD2.
     */
    fun categoryOf(tags: List<Pair<String, String>>): Cat? {
        val map = tags.toMap()
        if (map["amenity"] in FUEL) return Cat.FUEL
        if (map["amenity"] in FOOD) return Cat.FOOD
        if (map["tourism"] in LODGING) return Cat.LODGING
        return null
    }

    /**
     * Los POI crudos de la categoría [cat] a menos de [radiusM] metres de (lat, lng): ordenados
     * por distancia, **sin nombre no hay línea que pintar** (se descartan), los duplicados (mismo
     * nombre y posición a ~100 m, los tiles solapados repiten POI) salen una vez, y como máximo
     * [max].
     */
    fun nearby(
        raw: List<Raw>,
        lat: Double,
        lng: Double,
        radiusM: Double = RADIUS_M,
        cat: Cat,
        max: Int = MAX_RESULTS,
    ): List<Found> {
        val seen = HashSet<String>()
        return raw.mapNotNull { r ->
            if (categoryOf(r.tags) != cat) return@mapNotNull null
            if (r.name.isBlank()) return@mapNotNull null
            val m = haversineM(lat, lng, r.lat, r.lng)
            if (m > radiusM) return@mapNotNull null
            val key = r.name.lowercase() + "@" + (r.lat * 100).toInt() + "," + (r.lng * 100).toInt()
            if (!seen.add(key)) return@mapNotNull null
            Found(cat, r.name, r.lat, r.lng, m)
        }.sortedBy { it.meters }.take(max)
    }

    /**
     * Los tiles del mapa deslizante (zoom [zoom]) que cubren el cuadro de [radiusM] metres
     * alrededor de (lat, lng), con el tile del rider incluido y como máximo [maxTiles]: el
     * cableado los pasa a `org.mapsforge.core.model.Tile` y llama a `readPoiData` uno a uno.
     */
    fun tilesAround(
        lat: Double,
        lng: Double,
        radiusM: Double = RADIUS_M,
        zoom: Int = ZOOM,
        maxTiles: Int = MAX_TILES,
    ): List<TileBox> {
        val n = 1 shl zoom
        val clampedLat = lat.coerceIn(-85.05, 85.05)
        val dLat = radiusM / 111_320.0
        val dLng = radiusM / (111_320.0 * cos(Math.toRadians(clampedLat)).coerceAtLeast(0.01))
        val x0 = tileX(lng - dLng, n)
        val x1 = tileX(lng + dLng, n)
        val y0 = tileY(clampedLat + dLat, n)
        val y1 = tileY(clampedLat - dLat, n)
        val out = ArrayList<TileBox>()
        var y = y0
        while (y <= y1 && out.size < maxTiles) {
            var x = x0
            while (x <= x1 && out.size < maxTiles) {
                out += TileBox(x, y, zoom)
                x++
            }
            y++
        }
        return out
    }

    /** La línea del rider: «⛽ Repsol · 1,2 km» (o «· 350 m» cerca), la misma coma de siempre. */
    fun lineFor(f: Found): String {
        val dist = if (f.meters < 1000.0) "${f.meters.toInt()} m" else "%.1f".format(f.meters / 1000.0) + " km"
        return "${f.cat.glyph} ${f.name} · $dist"
    }

    private fun tileX(lng: Double, n: Int): Int =
        floor((lng + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)

    private fun tileY(lat: Double, n: Int): Int {
        val s = asinh(tan(Math.toRadians(lat.coerceIn(-85.05, 85.05))))
        return floor((1.0 - s / Math.PI) / 2.0 * n).toInt().coerceIn(0, n - 1)
    }

    private fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
            Math.sin(dLng / 2) * Math.sin(dLng / 2)
        return r * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
    }
}