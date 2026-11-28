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

    /** **El camino lo eligió el rider, no la pantalla.** Lo que el campo midió el 2026-11-24 (`pintado` con el
     *  móvil apagado, `frames=0`, y `espejo` con el móvil encendido, `pantalla TFT OFF`) es que la pantalla
     *  mandaba: `ACTION_SCREEN_OFF` saltaba a pintado, `ACTION_SCREEN_ON` saltaba a espejo, y el códec se
     *  paraba y se reconfiguraba en cada cambio, así que el socket de vídeo de la Kove se cerraba y el
     *  decoder perdía el stream (la lluvia de parpadeos del bolsillo). La mesa lo cierra: el camino es el
     *  ajuste del rider, y el estado de la pantalla escribe una línea y nada más. */
    fun pathAfterScreen(path: String, screenOn: Boolean): String = path

    /** La caída del ajuste perdido: una clave de prefs sin valor cae al **pintado**, que es el camino que no
     *  necesita consentimiento y no toca la pantalla del teléfono. `espejo` no se cae solo: el espejo es la
     *  elección del rider, y la app no la toma por él. */
    fun pathOf(stored: String): String = if (stored == ESPEJO) ESPEJO else PINTADO

    /** El pintado corre cuando el camino es pintado, y sólo cuando el camino no está vivo ya
     *  ([paintStartAllowed]). Con el móvil encendido el pintado pinta igual: la superficie del encoder es la
     *  TFT virtual, y el cuadro lo escribe la app, no el sistema. */
    fun paintShouldRun(path: String, paintPathAlive: Boolean): Boolean =
        path == PINTADO && paintStartAllowed(path, paintPathAlive)

    /** El espejo corre cuando el camino es espejo, hay consentimiento, el token no está gastado, y la
     *  pantalla del teléfono está encendida: `AUTO_MIRROR` copia la pantalla, y una pantalla apagada no
     *  tiene nada que copiar. La pantalla apagada **no** cambia el camino: la app espejada deja de mandar
     *  cuadro, y la línea lo dice. */
    fun mirrorShouldRun(path: String, consentGiven: Boolean, tokenSpent: Boolean, screenOn: Boolean): Boolean =
        path == ESPEJO && screenOn && mirrorStartAllowed(consentGiven, tokenSpent)

    /** **Un anillo, una superficie, una llave** (norma dura 2). El espejo es la pantalla de otra app
     *  (DMD2, OsmAnd, Google Maps), y esa app es la que gestiona su propio mando: la panel pintada no
     *  pinta llave en la superficie de otra app, porque dos superficies con dos llaves cada una es el bug
     *  que hizo que `●` copiara lo que el rider no estaba mirando. El anillo se pinta sólo en pintado. */
    fun ringPainted(path: String): Boolean = path == PINTADO

    /** La palabra de la fila, la que el rider lee en Ajustes y la que el log escribe. */
    fun pathLabel(path: String): String =
        if (path == ESPEJO) "Espejo (la pantalla del teléfono)" else "Pintado (la Kove pinta su cuadro)"

    /** La línea del camino, en las palabras del rider: una puerta sin línea no se puede comprobar en el campo
     *  (norma dura 5). La misma cadena la pinta la carta de Ajustes y la lee el log. */
    fun pathLine(path: String): String = when (path) {
        ESPEJO -> "la Kove espeja la pantalla del teléfono: la app que el rider abre (DMD2, OsmAnd, Maps) " +
            "gestiona su propio mando, y el anillo de la Kove no se pinta sobre esa pantalla"
        else -> "la Kove pinta su cuadro propio (teselas, cartas, anillo y ruta), y el cuadro entra a la " +
            "superficie de la TFT virtual por el encoder"
    }

    /** La línea del modo de encajar, en las palabras del rider. */
    fun modeLine(mode: String): String = when (mode) {
        MirrorFrame.CROP -> "la franja entre las bandas medidas del teléfono llena la TFT: la proporción se " +
            "conserva y las cartas no se cortan"
        MirrorFrame.FIT -> "la pantalla entera encaja en la TFT, con bandas de negro a los lados: ninguna " +
            "letra se corta"
        MirrorFrame.STRETCH -> "la pantalla entera estirada contra la TFT: es lo que el campo midió estirado"
        else -> mode
    }
}
