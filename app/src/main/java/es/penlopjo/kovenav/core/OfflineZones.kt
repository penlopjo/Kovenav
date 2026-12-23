package es.penlopjo.kovenav.core

/**
 * T4.1 — Catálogo de zonas de cartografía offline (parte pura, testeable en JVM).
 *
 * Los pre-generados de Mapsforge que BBBike sirve en `data.bbbike.org/osm/region/`
 * (ficheros estáticos que se regeneran cada semana): uno por comunidad autónoma.
 * Medido el 2026-12-23 con HEAD contra el índice real: **18 zonas** (16 comunidades
 * + Ceuta + Melilla), todas con HTTP 200. **Canarias no está**: BBBike no la
 * pre-genera (0 coincidencias en el índice de España), así que no aparece y no se
 * le inventa un slug.
 *
 * Los tamaños NO se guardan aquí: cambian con la regeneración semanal. Al descargar
 * se piden con HEAD (`Content-Length`) para el aviso de espacio libre, y la integridad
 * se verifica con el `.md5` que acompaña a cada zip. La atribución obligatoria
 * (© OpenStreetMap contributors + BBBike + mapsforge) vive en la UI, no en el catálogo.
 */
object OfflineZones {

    /** Una zona descargable: el slug de BBBike y el nombre que lee el rider. */
    data class Zone(val slug: String, val name: String)

    /** Raíz de los pre-generados de Mapsforge por región (medida, no inventada). */
    private const val BASE = "https://data.bbbike.org/osm/mapsforge/region/europe/spain"

    /**
     * Las 18 zonas medidas el 2026-12-23 (todas HTTP 200), en orden alfabético por slug.
     * Sin Canarias: BBBike no la pre-genera.
     */
    val all: List<Zone> = listOf(
        Zone("andalucia", "Andalucía"),
        Zone("aragon", "Aragón"),
        Zone("asturias", "Asturias"),
        Zone("cantabria", "Cantabria"),
        Zone("castilla-la-mancha", "Castilla-La Mancha"),
        Zone("castilla-y-leon", "Castilla y León"),
        Zone("cataluna", "Cataluña"),
        Zone("ceuta", "Ceuta"),
        Zone("extremadura", "Extremadura"),
        Zone("galicia", "Galicia"),
        Zone("islas-baleares", "Illes Balears"),
        Zone("la-rioja", "La Rioja"),
        Zone("madrid", "Comunidad de Madrid"),
        Zone("melilla", "Melilla"),
        Zone("murcia", "Región de Murcia"),
        Zone("navarra", "Navarra"),
        Zone("pais-vasco", "País Vasco"),
        Zone("valencia", "Comunidad Valenciana"),
    )

    /** URL directa del zip `.map` de Mapsforge de una zona. */
    fun zipUrl(slug: String): String = "$BASE/$slug/$slug.osm.mapsforge-osm.zip"

    /** URL del `.md5` que acompaña al zip (integridad de la descarga). */
    fun md5Url(slug: String): String = zipUrl(slug) + ".md5"

    /** La zona por slug, o null si no existe (p.ej. `canarias`). */
    fun bySlug(slug: String): Zone? = all.firstOrNull { it.slug == slug }
}