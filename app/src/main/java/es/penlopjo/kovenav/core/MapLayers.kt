package es.penlopjo.kovenav.core

import com.google.android.gms.maps.GoogleMap

/**
 * The map layers, as **one table** the phone (`KoveState.mapType`) and the tile cache of the bike
 * screen both read.
 *
 * The tile server layer codes are **measured from Europe** (bench, `z16` tile `31904/24400`,
 * `scale=2`, browser `User-Agent`):
 *
 * - `lyrs=m` → 200 PNG 512x512, 16,5 KB (carreteras)
 * - `lyrs=s` → 200 **JPEG** 512x512, 72,5 KB (**satélite, served from the EU**)
 * - `lyrs=y` → 200 **JPEG** 512x512, 85,0 KB (**híbrido**: satélite con las etiquetas de carreteras)
 * - `lyrs=p` → 200 JPEG 512x512, 27,7 KB (relieve)
 * - `lyrs=t` → 200 JPEG 512x512, 3,3 KB (solo etiquetas de relieve: casi lienzo vacío)
 * - `lyrs=h` → 200 **PNG de carreteras**: `h` is **not** a layer of the tile server. Asking hybrid as
 *   `h` gets roads back, and the rider reads it as `la TFT no pinta satélite`. Measured, so the table
 *   is written here as the codes the server answers, and `MapLayersTest` fixes them.
 *
 * The EEA rule (`satellite and hybrid map types are not available for your account and region`,
 * `Static Maps 403` in the field log) is the **Static Maps API** rule. It is not the rule of the tile
 * server, which answers satellite and hybrid from an EU account (measured above), so the bike screen
 * paints satellite: the layer is never normalized to roads.
 */
object MapLayers {

    /** El centinela de la ortofoto PNOA (lote 2 del rider, 2026-12-30): no es un `mapType` de
     *  Google, así que la mesa lo lleva aquí y [tileLayer] lo traduce a la capa `orto` del WMTS
     *  del IGN ([OrtoSource]). */
    const val ORTO_MAP_TYPE = -1

    /** The `/vt/lyrs=` code of the layer, exactly as the tile server answers it. */
    fun tileLyrs(mapType: Int): String = when (mapType) {
        GoogleMap.MAP_TYPE_SATELLITE -> "s"
        GoogleMap.MAP_TYPE_HYBRID -> "y"
        GoogleMap.MAP_TYPE_TERRAIN -> "p"
        else -> "m"
    }

    /** Satellite imagery needs more encoder bits than roads: a photo tile encodes far harder than
     *  the flat colours of a roads map, and the encoder bitrate is fixed at configure time. */
    fun isSatellite(mapType: Int): Boolean =
        mapType == GoogleMap.MAP_TYPE_SATELLITE || mapType == GoogleMap.MAP_TYPE_HYBRID
}
