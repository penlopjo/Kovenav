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

    /** The app's own map in a virtual display connected to the encoder. */
    const val VENTANA = "ventana"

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

    /** **La puerta del espejo se abre con el productor, no con la cadena `mode`**: abre si el productor del
     *  espejo no está montado, hay consentimiento y el token no está gastado. La medción del 2026-11-28: el
     *  servicio fijó `mode = espejo` al arrancar (móvil encendido) antes de llamar a la puerta, la puerta salió
     *  por `mode == espejo`, y el pintado no entró nunca: `sin productor de textura · sin escritor GL` y
     *  `frames=0` en cada latido. La cadena nombra el cuadro, y **la marca de «el camino está vivo» es el
     *  productor del codificador** (la misma regla que `paintStartAllowed`, medida el 2026-11-24). */
    fun mirrorDoorOpen(consentGiven: Boolean, tokenSpent: Boolean, mirrorPathAlive: Boolean): Boolean =
        !mirrorPathAlive && consentGiven && !tokenSpent

    /** The token is spent when a projection existed and is released. Releasing **no** projection (the
     *  auto-mirroring start without consent, the paint path taken at start) must not spend a token the
     *  rider never used, or `Iniciar mirroring` can never open the mirror afterwards. */
    fun tokenSpentOnRelease(projectionAlive: Boolean): Boolean = projectionAlive

    /** A consent accepted after the service is already running: `startMirror` returns at its own door
     *  (the sockets are open), so the mirror must be opened by the start that carries the consent. */
    fun openMirrorOnConsent(consentJustArrived: Boolean, socketsAlive: Boolean): Boolean =
        consentJustArrived && socketsAlive

    /** **El camino lo da la puerta de entrar, no un ajuste del rider** (la lectura del rider del 2026-11-28,
     *  y las dos tandas del 2026-11-24: `pintado` con el móvil apagado, `frames=0`, y `espejo` con el móvil
     *  encendido, `pantalla TFT OFF`). Con el móvil encendido la TFT espeja la pantalla; con el móvil apagado
     *  la app pinta su cuadro. Lo que sí es regla es que **el códec no se para al cambiar de camino**: cambiar
     *  de productor (la textura del espejo o el bitmap del pintado) es cambiar la superficie, no el códec, y
     *  `stop()` + `configure()` cerraba el socket de vídeo de la Kove (la lluvia de parpadeos, `frames=0`). */
    /** **La opción A del rider (2026-12-10): pantalla encendida, la TFT espeja la pantalla del
     *  teléfono.** Medido el mismo día en campo: dentro de la ventana propia la tarjeta de giro del
     *  SDK sale `vis=0 0x0` (log 20:36:02, `TurnCardContainerLayout vis=0 0x0`) — el SDK no maqueta
     *  su carta dentro de una ventana del servicio —, así que en la ventana no hay cabecera ni pie
     *  que pintara nadie. La pantalla del teléfono sí es la superficie donde la carta del SDK vive,
     *  y el espejo la copia tal cual. Sin consentimiento de captura la puerta del espejo queda
     *  cerrada y el pintado toma el encoder (la regla de siempre, [mirrorStartAllowed]). La cadena
     *  `VENTANA` se conserva: la ventana propia sigue existiendo para el banco, pero la puerta de la
     *  pantalla ya no la elige. */
    fun pathOfScreen(screenOn: Boolean): String = if (screenOn) ESPEJO else PINTADO

    /** **Con la opcion Android Auto on, el camino del panel es pintado en los dos estados de la pantalla**
     *  (la lectura del rider del 2026-12-05: Android Auto debe funcionar con el móvil encendido y apagado).
     *  No es una limitación técnica: el frame de Android Auto es un bitmap que el escritor GL pinta igual
     *  con el móvil en la mano que en el bolsillo — `startPintado` está documentado como «el móvil encendido
     *  o dormido». Lo que cambiaba era el enrutado: encendida → ventana (sin escritor GL), y la puerta de
     *  Android Auto se negaba a dialar ahí. Con la opcion on el camino se fija a pintado; con la opcion off
     *  el enrutado natural se conserva (la opcion no sustituye nada). */
    fun panelPathForScreen(screenOn: Boolean, androidAutoOn: Boolean): String =
        if (androidAutoOn) PINTADO else pathOfScreen(screenOn)

    fun screenTarget(appPanelSelected: Boolean, currentPath: String, screenOn: Boolean, androidAutoOn: Boolean = false): String =
        if (appPanelSelected) panelPathForScreen(screenOn, androidAutoOn) else currentPath

    /** El pintado corre cuando el camino es pintado, y sólo cuando el camino no está vivo ya
     *  ([paintStartAllowed]). Con el móvil encendido el pintado no entra: la superficie la escribe la display
     *  del espejo. */
    fun paintShouldRun(path: String, paintPathAlive: Boolean): Boolean =
        path == PINTADO && paintStartAllowed(path, paintPathAlive)

    /** El espejo corre cuando el camino es espejo, hay consentimiento, el token no está gastado, y la
     *  pantalla del teléfono está encendida: `AUTO_MIRROR` copia la pantalla, y una pantalla apagada no
     *  tiene nada que copiar. La pantalla apagada **no** cambia el camino de golpe: la app espejada deja de
     *  mandar cuadro, y la línea lo dice. */
    fun mirrorShouldRun(path: String, consentGiven: Boolean, tokenSpent: Boolean, screenOn: Boolean): Boolean =
        path == ESPEJO && screenOn && mirrorStartAllowed(consentGiven, tokenSpent)

    /** **La pantalla no cambia el camino** (la lectura del rider del 2026-11-28, con la puerta de entrar
     *  predefinida: `Iniciar mirroring` con el móvil encendido da el espejo, y el pintado entra cuando el móvil
     *  se duerme). La puerta de la pantalla escribe lo que el camino hace con el estado medido: en espejo, con
     *  la pantalla apagada el sistema deja de volcar contenido y el espejo se apaga, **el camino sigue espejo y
     *  el códec no se para**; en pintado, con la pantalla encendida el pintado sigue pintando. Una puerta sin
     *  línea no se puede medir en campo (norma dura 5). */
    fun screenLine(path: String, screenOn: Boolean): String = when {
        path == ESPEJO && screenOn -> "el móvil encendió la pantalla: la display del espejo vuelve a volcar cuadro"
        path == ESPEJO -> "el móvil apagó la pantalla: el espejo se apaga (la display virtual queda en OFF), el " +
            "camino sigue espejo y el códec no se para"
        path == PINTADO && screenOn -> "el móvil encendió la pantalla: el pintado sigue pintando su cuadro, el " +
            "camino no cambia"
        path == PINTADO -> "el móvil apagó la pantalla: el pintado sigue pintando (la app nunca necesitó la pantalla)"
        else -> "el camino no está vivo: la pantalla no cambia nada"
    }

    /** **Un anillo, una superficie, una llave** (norma dura 2). El espejo es la pantalla de otra app
     *  (DMD2, OsmAnd, Google Maps), y esa app es la que gestiona su propio mando: la panel pintada no
     *  pinta llave en la superficie de otra app, porque dos superficies con dos llaves cada una es el bug
     *  que hizo que `●` copiara lo que el rider no estaba mirando. El anillo se pinta sólo en pintado. */
    fun ringPainted(path: String): Boolean = path == PINTADO || path == VENTANA

    /** La línea del modo de encajar, en las palabras del rider. */
    fun modeLine(mode: String): String = when (mode) {
        MirrorFrame.FIT -> "la pantalla entera encaja en la franja visible de la TFT sin deformarse"
        MirrorFrame.STRETCH -> "la pantalla entera llena la franja visible de la TFT: los gráficos se estiran"
        else -> mode
    }
}
