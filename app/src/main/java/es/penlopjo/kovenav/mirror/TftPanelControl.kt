package es.penlopjo.kovenav.mirror

/**
 * The panel camera the handlebar can move, with **no** GoogleMap under it.
 *
 * `TftWindow` implements it on the virtual display (a NavView the phone copies);
 * [TftPaintPanel] implements it in the paint mode, where the panel is a view tree painted
 * on the encoder surface and the camera is plain numbers. The two paths share this interface
 * so the handlebar (`▲▼`, `◎`, `ENTER`), `TftUiOps` and `MapPreviewActivity` keep calling the
 * same doors in both modes, and the mirror rule in [CameraMirror] (`la cámara la manda la TFT`
 * with the phone asleep) is not duplicated.
 *
 * `frameNow()` in the paint mode frames the route with the numbers [MapCentre] gives
 * (the envelope bounds, the zoom that fits them), not with the SDK `overview()`, which needs
 * a live navigator and an activity.
 */
interface TftPanelControl {
    fun zoomIn()
    fun zoomOut()
    fun centerOnUser()
    fun northUp()
    fun frameNow()
    fun panBy(dRow: Int, dCol: Int)
    fun describe(): String
    fun close()
}
