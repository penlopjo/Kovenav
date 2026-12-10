package es.penlopjo.kovenav.kove

import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.ModeBurstRules
import es.penlopjo.kovenav.core.RemoteCursor
import es.penlopjo.kovenav.core.RemoteUiFocus

/**
 * **Las puertas del mando, solas.** Sale de `RemoteControlManager.kt` por la regla dura 9 de AGENTS.md, y
 * por la norma dura 5: cada pulsación escribe una línea de log con la palabra que el rider lee, el modo, la
 * tecla corta/larga y el burst de `● doble` viven aquí, y el manager queda para el estado de conexión y el
 * `KeyEvent` que Android reparte.
 */
internal fun RemoteControlManager.shortOf(key: RemoteControlManager.Key) = when (key) {
    RemoteControlManager.Key.UP -> RemoteControlManager.Action.UP_CLICK
    RemoteControlManager.Key.DOWN -> RemoteControlManager.Action.DOWN_CLICK
    RemoteControlManager.Key.LEFT -> RemoteControlManager.Action.LEFT_CLICK
    RemoteControlManager.Key.RIGHT -> RemoteControlManager.Action.RIGHT_CLICK
    RemoteControlManager.Key.CENTER -> RemoteControlManager.Action.CENTER_CLICK
    // The unit has no short power press; if a re-mapped unit sends one, it is the same
    // navigation action as the held one.
    RemoteControlManager.Key.POWER -> RemoteControlManager.Action.POWER_LONG
}

internal fun RemoteControlManager.longOf(key: RemoteControlManager.Key) = when (key) {
    RemoteControlManager.Key.UP, RemoteControlManager.Key.DOWN -> shortOf(key)  // auto-repeat: the stream of short presses wins
    RemoteControlManager.Key.LEFT, RemoteControlManager.Key.RIGHT, RemoteControlManager.Key.POWER -> RemoteControlManager.Action.POWER_LONG
    RemoteControlManager.Key.CENTER -> RemoteControlManager.Action.CENTER_LONG
}

internal fun RemoteControlManager.fire(action: RemoteControlManager.Action) {
    KoveLog.add("mando", "QXS-001 código $lastCode ${action.label} → ${action.desc}")
    listeners.forEach { l ->
        runCatching { l(action) }.onFailure { e ->
            KoveLog.add("mando", "${action.label} falló: ${e.message}")
        }
    }
    runCatching { apply(action) }.onFailure { e ->
        KoveLog.add("mando", "${action.label} no se aplicó: ${e.message}")
    }
    // Last, because the delegated keys write `KoveState.handlebarKey` inside
    // [HandlebarKeyManager.dispatch] and the phone UI should show the remote name (▲,
    // ●) of the press, not the internal key name.
    KoveState.handlebarKey.value = "mando ${action.label} → ${action.desc}"
}

/** Applies an action. Zoom and centre go through [HandlebarKeyManager], so the phone
 *  that owns the camera and the panel that owns it when the phone sleeps keep one
 *  single rule, and the ENTER listener of the guidance mute is reused. */
internal fun RemoteControlManager.apply(action: RemoteControlManager.Action) {
    // Modo cursor AA (banco 2026-12-07): mientras haya frame proyectado y el rider haya
    // entrado con `● larga`, ▲▼◀▶ mueven el cursor que las superficies dibujan sobre el
    // frame y `●` toca sus coordenadas (la puerta del toque vive en el enlace). El resto
    // de acciones no tienen nada que hacer aquí: el modo se sale con `● larga`.
    if (RemoteCursor.active) {
        when (action) {
            RemoteControlManager.Action.UP_CLICK -> { RemoteCursor.move(0, -1); cursorLog() }
            RemoteControlManager.Action.DOWN_CLICK -> { RemoteCursor.move(0, 1); cursorLog() }
            RemoteControlManager.Action.LEFT_CLICK -> { RemoteCursor.move(-1, 0); cursorLog() }
            RemoteControlManager.Action.RIGHT_CLICK -> { RemoteCursor.move(1, 0); cursorLog() }
            // El toque al cursor sale por la puerta del enlace (el interceptor): el ▶ retenido
            // llega aquí como CENTER_CLICK (longRunnable) y el ● nunca llegaría.
            RemoteControlManager.Action.CENTER_CLICK -> {
                val interceptor = androidAutoKeyInterceptor
                if (interceptor == null) {
                    KoveLog.add("mando", "el toque al cursor no encontró puerta: sesión autónoma muerta")
                } else {
                    interceptor(RemoteControlManager.Key.CENTER, true)
                }
            }
            else -> Unit
        }
        return
    }
    when (action) {
        RemoteControlManager.Action.POWER_LONG -> toggleNavigation()
        RemoteControlManager.Action.CENTER_LONG -> switchMode()
        // ▲▼ are the zoom in modo mapa(zoom), they move the ring in modo UI, and in modo
        // mapa(paneo) (see [MapCentre]) the four direction keys
        // walk the camera a quarter of the visible screen, which is how a rider with gloves
        // aims the centre of the map without touching the phone.
        RemoteControlManager.Action.UP_CLICK -> when (modeInFront()) {
            RemoteControlManager.Mode.UI -> RemoteUiFocus.moveUp()
            RemoteControlManager.Mode.MAP_PAN -> HandlebarKeyManager.dispatchPan(1, 0)
            RemoteControlManager.Mode.MAP_ZOOM -> HandlebarKeyManager.dispatch(HandlebarKey.UP)
        }
        RemoteControlManager.Action.DOWN_CLICK -> when (modeInFront()) {
            RemoteControlManager.Mode.UI -> RemoteUiFocus.moveDown()
            RemoteControlManager.Mode.MAP_PAN -> HandlebarKeyManager.dispatchPan(-1, 0)
            RemoteControlManager.Mode.MAP_ZOOM -> HandlebarKeyManager.dispatch(HandlebarKey.DOWN)
        }
        RemoteControlManager.Action.LEFT_CLICK -> when (modeInFront()) {
            RemoteControlManager.Mode.UI -> RemoteUiFocus.moveLeft()
            RemoteControlManager.Mode.MAP_PAN -> HandlebarKeyManager.dispatchPan(0, -1)
            // The panel of capas and the chips de paradas have their own tile in the column of
            // the two screens, so ◀▶ do not duplicate them in modo mapa(zoom): the press
            // answers **in the log**, because a silent key is the dead remote the rider reads.
            RemoteControlManager.Mode.MAP_ZOOM -> KoveLog.add("mando", "◀ no hace nada en modo mapa(zoom)")
        }
        RemoteControlManager.Action.RIGHT_CLICK -> when (modeInFront()) {
            RemoteControlManager.Mode.UI -> RemoteUiFocus.moveRight()
            RemoteControlManager.Mode.MAP_PAN -> HandlebarKeyManager.dispatchPan(0, 1)
            RemoteControlManager.Mode.MAP_ZOOM -> KoveLog.add("mando", "▶ no hace nada en modo mapa(zoom)")
        }
        RemoteControlManager.Action.CENTER_CLICK -> when (modeInFront()) {
            RemoteControlManager.Mode.UI -> RemoteUiFocus.activate()
            // `●` no longer drops the centre as a stop: adding a point is no longer a door of
            // the remote (the finger's long press on the map, the `＋` of the rows and the
            // chips of paradas keep it). The press answers in the log, because a silent key
            // is the dead remote the rider reads (same rule as ◀▶ in modo mapa(zoom)).
            RemoteControlManager.Mode.MAP_PAN -> KoveLog.add("mando", "● no hace nada en modo mapa(paneo)")
            RemoteControlManager.Mode.MAP_ZOOM -> HandlebarKeyManager.dispatch(HandlebarKey.ENTER)
        }
        // `● doble`: con frame proyectado entra y sale del modo cursor (banco 2026-12-07, opción
        // A del rider: el ● largo lo roba el perfil Bluetooth headset y salta Gemini -- medido a
        // las 17:12, logcat FloatyActivity --). Sin Android Auto encendido `● doble` sigue siendo
        // la flecha atrás de la pantalla en frente (see [RemoteUiFocus.escape]): el menú conoce
        // sus sub-pantallas, el mapa los paneles compartidos, el panel el suyo. La puerta escribe
        // estado Compose y termina activities, así que corre en el hilo principal.
        RemoteControlManager.Action.ESCAPE -> if (RemoteCursor.available) {
            val on = RemoteCursor.toggle()
            KoveLog.add(
                "mando",
                if (on) "modo cursor AA: ▲▼◀▶ mueven el cursor · ● toca su punto · ● doble sale"
                else "modo cursor AA apagado: el mando vuelve a sus roles",
            )
            announce(
                if (on) "Modo cursor AA: ▲▼◀▶ mueven el cursor · ● toca" else "Modo cursor AA apagado",
            )
        } else {
            runOnMain { RemoteUiFocus.escape() }
        }
    }
}

/** What the rider reads on the phone when a press changes the mode (see [switchMode]).
 *  The line names the mode the rider has **entered**, and what ▲▼◀▶ and
 *  `●` do in it: the rider reads the toast in the field, with gloves on. */
/** La línea de log del cursor: dónde quedó, en palabras de frame (la misma escala que
 *  lee el pintado y el toque del enlace). */
private fun RemoteControlManager.cursorLog() {
    KoveLog.add("mando", "cursor AA en (${RemoteCursor.x}, ${RemoteCursor.y})")
}

internal fun RemoteControlManager.modeToast() = when (mode.value) {
    RemoteControlManager.Mode.UI -> "Modo UI: ▲▼◀▶ mueven el anillo · ● acciona"
    RemoteControlManager.Mode.MAP_PAN -> "Modo mapa(paneo): ▲▼◀▶ mueven la cámara · ● nada"
    RemoteControlManager.Mode.MAP_ZOOM -> "Modo mapa(zoom): ▲▼ zoom · ◀▶ nada · ● centrar y voz"
}

/** The words the log prints for a mode: `mapa(zoom)` / `mapa(paneo)` are the words the
 *  tiles, the KDocs and the toast use, so the log of the field and the screen say the
 *  same thing. */
internal fun RemoteControlManager.modeLabel(m: RemoteControlManager.Mode) = when (m) {
    RemoteControlManager.Mode.UI -> "UI (foco en los controles)"
    RemoteControlManager.Mode.MAP_PAN -> "mapa(paneo)"
    RemoteControlManager.Mode.MAP_ZOOM -> "mapa(zoom)"
}

/**
 * The words the **painted Kove card** prints for the mode: the same door as [modeToast], cut for
 * the card width the panel pays (`KoveSize.GUIDE_CARD_W`, 230 dp), in the two rows the type scale
 * gives (`KoveSp.TITLE` the name, `KoveSp.BODY` the keys).
 *
 * The field reports that fixed it: 2026-11-23 *los avisos de cambio de modo del mando no se
 * muestran en la TFT* (the line lived **after** the `ringLive` gate, which is false for the two map
 * modes), and 2026-11-24 with the frames flowing *no se ven los toast de cambio de modo del mando
 * remoto en la TFT*. A Toast is a phone surface: in the pocket there is no phone. The line the panel
 * painted was drawn on the ring canvas at the edge of the top strip (`y = topStrip + tile`), at
 * `KoveSp.META` — 12 sp × 2,0 × 0,7 = **16,8 px = 1,68 mm** at the head-unit pitch, 12 px tall, over
 * the tile column (`x 18..450`), 4 px under the strip. Measured on `tmp/field/2026-11-24-toast-tft`.
 * The rider read nothing. The words here are the same words, in a card the band pays, at the floor
 * the table defines, and the two rows are the shortest the rider can read at speed.
 */
internal fun RemoteControlManager.modeCardLines(): Pair<String, String> = when (mode.value) {
    RemoteControlManager.Mode.UI -> "Modo UI" to "▲▼◀▶ anillo · ● acciona"
    RemoteControlManager.Mode.MAP_ZOOM -> "Modo mapa(zoom)" to "▲▼ zoom · ● centrar+voz"
    RemoteControlManager.Mode.MAP_PAN -> "Modo mapa(paneo)" to "▲▼◀▶ cámara · ● nada"
}

/** The prefs write of the mode, guarded as the door itself: a JVM unit test has no prefs,
 *  and the mode keeps working in memory (see [modePersist]). */internal fun RemoteControlManager.persistMode() {
    modePersist?.invoke(mode.value)
}

internal fun RemoteControlManager.announce(text: String) {
    val show = toast ?: return
    // A Toast needs a looper, and the press can arrive on the binder thread of the volume
    // provider, so the toast goes through the same main-thread post as the escape.
    runOnMain { show(text) }
}

/** The words of the press, cut for the painted card, with the life the rule gives. **One burst at a
 *  time**: the press replaces the words of the previous one, so the panel paints one announcement and
 *  the newer press is never queued behind an older one. */
internal fun RemoteControlManager.postBurst() {
    val (t, k) = modeCardLines()
    modeBurst.value = ModeBurstRules.burst(t, k, System.currentTimeMillis())
}

/** The expiry, guarded. The panel posts this at the end of the life; a burst that has not expired
 *  stays, so a late post of an older press cannot kill the words of the newer one (the same guard
 *  rule the log doors use). */
internal fun RemoteControlManager.expireBurst(nowMs: Long) {
    val b = modeBurst.value ?: return
    if (ModeBurstRules.visible(b, nowMs)) return
    modeBurst.value = null
    KoveLog.add(
        "pintado",
        "el aviso del modo se borra: \"${b.title}\" vivió ${b.lifeMs} ms · la banda queda libre",
    )
}

/** `●` long: the cycle UI → modo mapa(zoom) → modo mapa(paneo) → UI. The three modes are
 *  a **cycle**, not a toggle: a rider panning has to be able to go back to the zoom of the
 *  camera without leaving modo mapa and re-entering it, and a toggle of two states cannot
 *  say which of the two map answers the rider is in.
 *
 *  The cycle **runs only on a screen that shows a map** (see [mapScreenInFront]): the
 *  mapa of the phone and the panel with the phone asleep. On the menu or with no screen
 *  in front the press changes nothing — not even the mode the rider will get back when
 *  the map opens again — and it answers in the log and the toast, because a silent
 *  press is the dead remote the rider reads. */
internal fun RemoteControlManager.switchMode() {
    if (!mapScreenInFront()) {
        KoveLog.add(
            "mando",
            "● long outside the map screens: el mode stays ${modeLabel(mode.value)} (screen in front: '${RemoteUiFocus.activeOwner.value}')",
        )
        announce("Modos mapa(zoom)/mapa(paneo) only on the screen that shows a map: el modo no cambia here")
        return
    }
    mode.value = nextMode(mode.value)
    persistMode()
    KoveLog.add("mando", "modo ${modeLabel(mode.value)}")
    // The toast belongs to the press: [switchMode] is the only door that changes
    // the mode, so the line read is the switch made at the press, not the default
    // mode at launch, and not the mode of the screen the rider has just changed to.
    announce(modeToast())
    // The painted panel answers the same press with the same words, as a burst that lives a small
    // time and is drawn **over** the band (no card pays a slot). The press is the only door that
    // changes the mode, so the burst belongs to the press, as the toast does.
    postBurst()
    // Entering UI mode draws the ring on the first control of the screen, so the rider
    // sees a control ringed at once and `●` has something to press.
    if (mode.value == RemoteControlManager.Mode.UI) RemoteUiFocus.ringTheFirst()
}
