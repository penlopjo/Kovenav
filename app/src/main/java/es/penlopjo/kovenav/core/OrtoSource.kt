package es.penlopjo.kovenav.core

/**
 * La ortofoto de España (PNOA) como fuente ráster (rider 2026-12-30: «pnoa»). El lote 2 de la
 * tarjeta de vistas pinta la foto del rider **sobre** la carta OSM: no es un motor más, así que
 * router, POI y guía siguen siendo los del motor elegido.
 *
 * PNOA se sirve por **WMTS** (`www.ign.es/wmts/pnoa-ma`, capa `OI.OrthoimageCoverage`,
 * `GoogleMapsCompatible` — la rejilla slippy de siempre, 256 px): una tesela `(z, x, y)` se pide
 * como `GetTile` KVP. El WMS clásico (`/wms/pnoa-ma`) **ya no existe** (404 medido el 2026-12-30);
 * ése fue el lienzo gris del campo. [tileUrl] y [tilePath] son **puros** (cadena y números) para
 * que el test JVM fije la geometría antes de tocar la red; el endpoint y la capa viven en estas
 * constantes: si IGN las renombra, el cambio es una línea, y la receta D (sin reintentos, error =
 * línea de log y la superficie degrada a la carta) cubre el día que el servidor no conteste.
 *
 * El WAF del IGN devuelve 403 a las peticiones sin user-agent de navegador; el que manda
 * [TftMapSource] es uno de Chrome en Android, así que pasa (medido: GetTile 200 con JPEG).
 *
 * Atribución: CC-BY del IGN PNOA; la línea de atribución la pinta la superficie (pie de la
 * tarjeta), no este objeto.
 */
object OrtoSource {

    /** Endpoint WMTS del PNOA (IGN). */
    const val ENDPOINT = "https://www.ign.es/wmts/pnoa-ma"

    /** Capa de ortofoto del PNOA («Imágenes de satélite Sentinel y ortofotos PNOA»); si IGN la
     *  renombra, se cambia aquí y en nada más. */
    const val LAYER = "OI.OrthoimageCoverage"

    /** La rejilla: la misma slippy de Google (2^z columnas, teselas de 256 px), así que la cola
     *  y la caché de teselas no necesitan otra proyección. */
    const val TILE_MATRIX_SET = "GoogleMapsCompatible"

    /** Lado de la tesela pedida, en píxeles (la rejilla del proyecto es de [MapProject]). */
    const val TILE_PX = 256

    /** El host, para el socket ligado a los datos del teléfono. */
    const val HOST = "www.ign.es"

    /** La query del `GetTile` de una tesela (sin esquema, host ni ruta). */
    private fun tileQuery(z: Int, x: Int, y: Int): String =
        "service=WMTS&version=1.0.0&request=GetTile&layer=$LAYER" +
            "&style=default&tilematrixset=$TILE_MATRIX_SET&format=image/jpeg" +
            "&tilematrix=$z&tilerow=$y&tilecol=$x"

    /** La URL de una tesela: WMTS GetTile, JPEG. */
    fun tileUrl(z: Int, x: Int, y: Int): String = "$ENDPOINT?${tileQuery(z, x, y)}"

    /** La ruta y query del WMTS (sin esquema ni host): la línea de petición la escribe el
     *  socket a mano en [TftMapSource], que necesita host y ruta por separado. La ruta lleva el
     *  camino entero (`/wmts/pnoa-ma?service=…`): con sólo la query el servidor no contesta. */
    fun tilePath(z: Int, x: Int, y: Int): String =
        "/wmts/pnoa-ma?${tileQuery(z, x, y)}"

    /** La clave de caché de la tesela: la misma forma que usa la cola de [MapPrefetch]
     *  (`z_x_y_layer`), con la capa `orto`. */
    fun tileKey(z: Int, x: Int, y: Int) = "${z}_${x}_${y}_orto"
}