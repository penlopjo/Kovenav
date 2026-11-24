package es.penlopjo.kovenav.core

/**
 * The door between the two mirror paths, as a state rule (never inside a layout, never inside the
 * service's own bookkeeping).
 *
 * The field measured it twice on 2026-11-24 (`2026-11-24-wifi-app-join`, `2026-11-24-tft-starting-nav`):
 * the bike screen stayed on `Starting full screen nav...` while the whole link was alive — BLE paired,
 * MTU 247, the three TFT ports listening, `control handshake done`, `TFT opened the video port`. The
 * beat line read `frames=0 bytes=0KB … sin escritor GL` every 5 s and `estado:sin ventana display=-1`.
 * The paint path had never started, because `startEspejo` with no capture consent **used `mode` as the
 * "log this line once" marker**: it wrote `mode = "pintado"` and returned, and `startPintado` opens
 * with `if (mode == "pintado") return`. The marker closed the door it was supposed to open, so the GL
 * writer, the panel, the tile queue, the GPS feed and the paint loop never existed, and the head unit
 * never received a byte on the video socket.
 *
 * The rule: `mode` names the picture the bike screen is getting, and **the marker of a started paint
 * path is the paint path itself** (`frameSource != null`), not the mode string. A mode string alone can
 * never block a start.
 */
object MirrorPathGate {
    /** The encoder is fed by the phone screen (`MediaProjection` + virtual display). */
    const val ESPEJO = "espejo"

    /** The encoder is fed by the app's own frame (no display, the phone can sleep). */
    const val PINTADO = "pintado"

    /** Nothing is running yet. */
    const val NONE = ""

    /** The paint path may start: it is blocked **only** when the path is genuinely alive (the panel and
     *  the frame source exist). A `mode` of `"pintado"` with no frame source is the bug: the marker
     *  closed the door, so `startPintado` returned and the encoder never got a GL writer. */
    fun paintStartAllowed(mode: String, paintPathAlive: Boolean): Boolean =
        !(mode == PINTADO && paintPathAlive)

    /** The mirror can only exist with the rider's capture consent, and the consent token builds exactly
     *  one virtual display. Without consent, or with the token spent, the mirror door stays closed and
     *  the paint path takes the encoder. */
    fun mirrorStartAllowed(consentGiven: Boolean, tokenSpent: Boolean): Boolean =
        consentGiven && !tokenSpent

    /** The token is spent when a projection existed and is released. Releasing **no** projection (the
     *  auto-mirroring start without consent, the paint path taken at start) must not spend a token the
     *  rider never used, or `Iniciar mirroring` can never open the mirror afterwards. */
    fun tokenSpentOnRelease(projectionAlive: Boolean): Boolean = projectionAlive

    /** A consent accepted after the service is already running: `startMirror` returns at its own door
     *  (the sockets are open), so the mirror must be opened by the start that carries the consent. */
    fun openMirrorOnConsent(consentJustArrived: Boolean, socketsAlive: Boolean): Boolean =
        consentJustArrived && socketsAlive
}
