package es.penlopjo.kovenav.core

/**
 * The encoder bits per pixel, chosen by the layer the rider picked, and the rule of the restart.
 *
 * The measured numbers are in [PresentationEncoder.configureEncoder]: 2 bits/px kept the bike wire
 * happy with P-frames (~2 KB per frame at 30 fps), and a satellite/hybrid screen is a **photograph**,
 * which at the same bitrate encodes far coarser than the flat colours of a roads map — the rider reads
 * the blocky smear on the bike screen. So photo pays 3, roads pay 2, and the choice is the layer.
 *
 * The factor is read when the encoder is configured, so a rider who changes `Foto` → `Mapa` (or the
 * bike panel chip `Híbrida` → `Carretera`) mid-ride gets the tiles of the new layer and the bitrate of
 * the old one: the same stream cost for a photograph, or 1.5× the wire for a roads map. The rule is the
 * restart, and the restart is only the paint path (the app owns the encoder surface with the phone
 * asleep; awake, the surface is the virtual display's, so the factor of the mirror is fixed at
 * `Iniciar mirroring`, and the log says so).
 */
object TftBitFactor {
    /** The photograph: satellite and hybrid (the hybrid is the photo with labels on top). */
    const val PHOTO = 3

    /** The flat colours: roadmap and terrain/relief. */
    const val ROAD = 2

    /** The factor of the layer the rider picked (`MapLayers.isSatellite` is the same gate the tiles use). */
    fun of(mapType: Int): Int = if (MapLayers.isSatellite(mapType)) PHOTO else ROAD

    /** La vía espejo paga siempre la fotografía: la pantalla del teléfono es la app que el rider espeja
     *  (DMD2, Google Maps, OsmAnd), y una fotografía a 2 bits/px codifica borrosa. kovemirror usa
     *  `width * height * 3` en sus dos codificadores. El cuadro del espejo cambia entero (una app ajena
     *  repinta su interfaz), así que el intervalo de cuadro clave es **1**: lo que el campo midió parpadeando
     *  es un P-frame de un stream que el decoder perdió, y un keyframe lo recupera. */
    const val MIRROR = PHOTO
    const val MIRROR_KEYFRAMES = 1

    /** El pintado paga por capa ([of]) y un cuadro clave cada 5 segundos: la app pinta un mapa de colores planos que
     *  cambia poco, y el cable del hotspot de la Kove aguantó 2 bits con P-frames (~2 KB por cuadro a
     *  30 fps) en la mesa. */
    const val PAINT_KEYFRAMES = 5

    /** La mesa de bits por camino: espejo = fotografía fija, pintado = la capa elegida. */
    fun ofPath(path: String, mapType: Int): Int =
        if (path == MirrorPathGate.ESPEJO || path == MirrorPathGate.VENTANA) MIRROR else of(mapType)

    /** La mesa de keyframes por camino. */
    fun keyframesOfPath(path: String): Int =
        if (path == MirrorPathGate.ESPEJO || path == MirrorPathGate.VENTANA) MIRROR_KEYFRAMES else PAINT_KEYFRAMES

    /** A factor change is a codec reconfigure; the same factor is not a restart. The paint loop asks this
     *  every beat, so the function must answer false for a layer that pays the same. */
    fun needsRestart(currentBits: Int, newBits: Int): Boolean = currentBits != newBits

    fun needsRestart(currentBits: Int, currentKeyframes: Int, newBits: Int, newKeyframes: Int): Boolean =
        currentBits != newBits || currentKeyframes != newKeyframes
}
