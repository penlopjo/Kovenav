package es.penlopjo.kovenav.core

/**
 * Las vistas que existen por motor de cartografía (rider 2026-12-30: «cuando estamos en osm,
 * en la tarjeta de vista, los iconos de Mapa, Foto, hibrida, relieve, no tienen sentido»).
 *
 * Una sola tabla para las dos superficies (norma dura 3): el panel del móvil y el de la TFT
 * pintan [viewsOf] del motor en vigor, así que con carta OSM no nacen cuatro claves de anillo
 * que no pintan nada distinto. La vista de Google vive en `KoveState.mapType` (se recuerda sola
 * al cambiar de motor y volver); la de OSM es la del estilo mapsforge y no tiene más estados.
 *
 * La ortofoto en OSM (lote 2 del rider) entrará aquí como [MapViewKind.ORTO], no como motor:
 * router, POI y guía siguen siendo los del motor elegido.
 *
 * La conversión a los enteros de `com.google.android.gms.maps.GoogleMap` vive en la capa de UI
 * (que ya importa la clase): esta regla es pura y se testea en JVM.
 */
enum class MapViewKind {
    /** `Mapa`: la carta de calle del motor. */
    NORMAL,

    /** `Foto`: teja satelital sola. */
    SATELLITE,

    /** `Híbrida`: teja satelital con etiquetas de carretera. */
    HYBRID,

    /** `Relieve`: carta física con sombreado. */
    TERRAIN,

    /** `OSM`: el estilo mapsforge de la zona descargada. */
    OSM,

    /** `Ortofoto`: la foto aérea PNOA del rider (lote 2, 2026-12-30); sobre la carta OSM, no
     *  como motor: router, POI y guía siguen siendo los del motor elegido. */
    ORTO,
}

object MapViews {

    /** Las vistas que el rider puede tocar con este motor, en el orden en que se pintan. */
    fun viewsOf(source: MapSource): List<MapViewKind> = when (source) {
        MapSource.Google ->
            listOf(MapViewKind.NORMAL, MapViewKind.SATELLITE, MapViewKind.HYBRID, MapViewKind.TERRAIN)
        MapSource.Osm -> listOf(MapViewKind.OSM, MapViewKind.ORTO)
    }

    /** Las vistas de Google: la fila de la tarjeta de vistas y la tabla de `TftBitFactor` las
     *  leen juntas, para que ninguna superficie invente una capa que no pinta. */
    val googleOnly: List<MapViewKind> =
        listOf(MapViewKind.NORMAL, MapViewKind.SATELLITE, MapViewKind.HYBRID, MapViewKind.TERRAIN)
}