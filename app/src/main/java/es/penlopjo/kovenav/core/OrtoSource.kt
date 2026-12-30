package es.penlopjo.kovenav.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * La ortofoto de España (PNOA) como fuente ráster (rider 2026-12-30: «pnoa»). El lote 2 de la
 * tarjeta de vistas pinta la foto del rider **sobre** la carta OSM: no es un motor más, así que
 * router, POI y guía siguen siendo los del motor elegido.
 *
 * PNOA se sirve por WMS (`www.ign.es/wms/pnoa-ma`): una tesela slippy `(z, x, y)` se pide como
 * un `GetMap` cuyo `bbox` es la caja geográfica de esa tesela. [tileBBox] y [tileUrl] son
 * **puros** (cadena y números) para que el test JVM fije la geometría antes de tocar la red; el
 * layer del WMS y el endpoint viven en estas dos constantes: si IGN cambia el nombre del layer,
 * el cambio es una línea, y la receta D (sin reintentos, error = línea de log y la superficie
 * degrada a la carta) cubre el día que el servidor no conteste.
 *
 * Atribución: ODbL/CC-BY del IGN PNOA; la línea de atribución la pinta la superficie (pie de la
 * tarjeta), no este objeto.
 */
object OrtoSource {

    /** Endpoint WMS del PNOA (Centro de Descargas / IGN). */
    const val ENDPOINT = "https://www.ign.es/wms/pnoa-ma"

    /** Capa de ortofoto del PNOA; si IGN la renombra, se cambia aquí y en nada más. */
    const val LAYER = "ORTOFOTO"

    /** Lado de la tesela pedida al WMS, en píxeles (la rejilla del proyecto es de [MapProject]). */
    const val TILE_PX = 256

    /** La caja geográfica de la tesela `(z, x, y)` en grados, como la espera el WMS 1.1.1
     *  (`minx,miny,maxx,maxy`, lat/lng): Mercator web recortado al polo. */
    fun tileBBox(z: Int, x: Int, y: Int): String {
        val n = 2.0.pow(z.toDouble())
        val minX = x / n * 360.0 - 180.0
        val maxX = (x + 1) / n * 360.0 - 180.0
        // Inversa de Mercator web: la fracción f = ty/n mide desde el norte; la latitud es
        // atan(sinh(π (1 - 2f))). La tesela y=0 es el borde norte del mundo.
        fun latOf(f: Double): Double = Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * f))))
        val north = latOf(y / n)
        val south = latOf((y + 1) / n)
        val maxLat = min(north, 85.05112878)
        val minLat = max(south, -85.05112878)
        return "%.6f,%.6f,%.6f,%.6f".format(
            java.util.Locale.ROOT,
            minX,
            minLat,
            maxX,
            maxLat,
        )
    }

    /** La ruta y query del WMS (sin esquema ni host): la línea de petición la escribe el
     *  socket a mano en [TftMapSource], que necesita host y ruta por separado. */
    fun tilePath(z: Int, x: Int, y: Int): String {
        val url = tileUrl(z, x, y)
        // La línea de petición HTTP necesita la RUTA entera (`/wms/pnoa-ma?service=…`): con sólo
        // la query el servidor contesta 400 y ninguna tesela llega (campo 2026-12-30: lienzo gris).
        return "/" + url.substringAfter("://").substringAfter('/')
    }

    /** El host del WMS, para el socket ligado a los datos del teléfono. */
    const val HOST = "www.ign.es"

    /** La URL de una tesela: WMS GetMap 1.1.1, JPEG, caja de la tesela. */
    fun tileUrl(z: Int, x: Int, y: Int): String =
        "$ENDPOINT?service=WMS&version=1.1.1&request=GetMap&layers=$LAYER" +
            "&styles=&bbox=${tileBBox(z, x, y)}&width=$TILE_PX&height=$TILE_PX" +
            "&srs=EPSG:4326&format=image/jpeg"

    /** La clave de caché de la tesela: la misma forma que usa la cola de [MapPrefetch]
     *  (`z_x_y_layer`), con la capa `orto`. */
    fun tileKey(z: Int, x: Int, y: Int) = "${z}_${x}_${y}_orto"
}