package es.penlopjo.kovenav.core

/**
 * **Las reglas de escape y de slot de la UI de paradas, solas.** Sale de `KoveState.kt` por la regla dura 9
 * de AGENTS.md, y por la norma dura 3: la regla de **un solo slot** y la escalera de escape (`● doble`)
 * viven aquí, y `KoveState` queda como la mesa de Flows que el móvil y la panel pintada leen.
 *
 * **La regla que se conserva (regla dura 5):** cada puerta escribe la palabra que el rider lee, con el
 * `from` que nombra la superficie.
 */
/**
 * The escape ladder of the shared surfaces (`● doble` on the remote, see the escape door of
 * [RemoteUiFocus]): the routes block of the card closes first, then the route card itself, then the
 * layers panel, then the **whole** POI UI (the row of groups, the lists, the chip query and the results), because closing
 * only `poisOpen` left a list of paradas on screen with no group row to explain it (see
 * `ui/PhoneMapScreen.kt`).
 *
 * One door for the phone and the panel: the two screens draw these surfaces from the same
 * Flows, so `●●` on the bike screen closes what the rider is looking at. Returns true when a
 * level was closed, false at the root, so the screen answers in the log.
 */
internal fun KoveState.escapePanels(from: String): Boolean {
    if (routesOpen.value) {
        routesOpen.value = false
        KoveLog.add("mando", "escape: el bloque de rutas de la carta se cierra desde $from")
        return true
    }
    if (routeCardOpen.value) {
        routeCardOpen.value = false
        KoveLog.add("mando", "escape: la carta de ruta se cierra desde $from")
        return true
    }
    if (layersOpen.value) {
        layersOpen.value = false
        KoveLog.add("mando", "escape: el panel de capas se cierra desde $from")
        return true
    }
    val poiUi = poisOpen.value || searchChipQuery.value.isNotEmpty() ||
        (searchQuery.value.isNotEmpty() && KoveRuntime.searchResults.value.isNotEmpty())
    if (!poiUi) return false
    if (!searchSurfaceAllowed()) return false
    poisOpen.value = false
    // A query that came from a quick chip goes with the chip: leaving `Gasolinera` in the pill
    // re-fired the debounced search as free text (see `PhoneMapScreen.closePois`). Typed text
    // is not a chip, so it stays: escape is not a cleared search the rider typed.
    if (searchChipQuery.value.isNotEmpty()) searchQuery.value = ""
    searchChipQuery.value = ""
    KoveRuntime.searchResults.value = emptyList()
    KoveLog.add("mando", "escape: la UI de paradas se cierra desde $from")
    return true
}

/**
 * The layers panel and the search UI share the **same top slot** of the phone screen:
 * the panel is opaque and pinned `TopEnd`, and the quick-chips row and the results
 * cards land exactly under it (see the layout note at the panel in
 * `ui/PhoneMapScreen.kt`). Two panels in one slot are one panel the rider cannot read
 * nor press, and the ring presses controls that are not on screen, so the two are
 * **mutually exclusive** and the rule lives here, in the shared state, not in one
 * layout: the phone and the bike screen answer one same press.
 */
/** `🗺`: opening takes the slot, so the chips row goes with it -- **typed text included**
 *  (closing the chips row keeps the typed query, but here the pill would keep writing a debounced
 *  search whose list the panel paints over) -- and so does the routes block of the card, because
 *  the layers panel and the card's rows cannot both cover the map. Closing stays a plain close. */
internal fun KoveState.toggleLayers(from: String) {
    if (layersOpen.value) {
        layersOpen.value = false
        KoveLog.add("map", "panel de capas cerrada (desde $from)")
        return
    }
    if (poisOpen.value || searchChipQuery.value.isNotEmpty() || searchQuery.value.isNotEmpty()) {
        KoveLog.add("mando", "escape: la UI de paradas se cierra desde $from (el panel de capas takes la slot)")
        clearSearchUi()
    }
    if (routesOpen.value) {
        KoveLog.add("mando", "escape: el bloque de rutas se cierra desde $from (la carta de ruta es su única casa)")
        routesOpen.value = false
    }
    layersOpen.value = true
    KoveLog.add("map", "panel de capas abierta (desde $from)")
}

/**
 * `🛣`: the door of the routes block **inside the route card**, and the door that brings the card
 * back when the card has been closed (`Seguir` closes the card after guidance starts).
 * Opening takes the block, so the layers panel and the **whole** search UI go with it (typed text
 * included, same rule as [toggleLayers]: the pill would keep writing a debounced search whose
 * results the card paints over). Closing is a plain close. The tile is a visibility door for the
 * routes rows; it does not modify `Calcular`, `Seguir` or `Vaciar`.
 */
internal fun KoveState.toggleRoutes(from: String) {
    if (routesOpen.value) {
        routesOpen.value = false
        KoveLog.add("map", "bloque de rutas cerrado (desde $from)")
        return
    }
    if (layersOpen.value) {
        KoveLog.add("mando", "escape: el panel de capas se cierra desde $from (la carta toma su hueco)")
        layersOpen.value = false
    }
    if (poisOpen.value || searchChipQuery.value.isNotEmpty() || searchQuery.value.isNotEmpty()) {
        KoveLog.add("mando", "escape: la UI de paradas se cierra desde $from (la carta toma su hueco)")
        clearSearchUi()
    }
    routesOpen.value = true
    KoveLog.add("map", "bloque de rutas abierta (desde $from), la carta no cambia de comportamiento")
}

/** `Calcular` **abre** el bloque de filas de rutas de la carta: la tanda pinta las 4 rutas en el
 *  mapa, y las filas que van llegando (km, minutos, `✓` del tipo) se leen en la carta. Sin esta
 *  puerta la carta calculaba y no mostraba nada: el rider tocaba `Calcular` y la lista quedaba
 *  detrás de `🛣`, que es una puerta de visibilidad, no una tanda.
 *
 *  La exclusividad al abrir es la misma de [toggleRoutes]: el panel `🗺` y la UI de paradas
 *  entera van con el bloque, porque las filas de la carta no pueden taparse con los dos
 *  paneles. `Calcular` **no** cierra el bloque: una tanda que cierra la lista que el rider está
 *  leyendo no es una tanda, y `🛣` sigue siendo la puerta que lo cierra. */
internal fun KoveState.openRoutesBlock(from: String) {
    if (layersOpen.value) {
        KoveLog.add("mando", "escape: el panel de capas se cierra desde $from (la tanda abre el bloque de rutas de la carta)")
        layersOpen.value = false
    }
    if (poisOpen.value || searchChipQuery.value.isNotEmpty() || searchQuery.value.isNotEmpty()) {
        KoveLog.add("mando", "escape: la UI de paradas se cierra desde $from (la tanda abre el bloque de rutas de la carta)")
        clearSearchUi()
    }
    routesOpen.value = true
}

/** The **pill** is the door of the chips row (the finger tap on the bar, `●` on the ringed pill
 *  of the phone, `●` on the `P` of the painted column), and opening it takes the slot: the layers
 *  panel and the routes block go (the phone screen answers it in a `LaunchedEffect`
 *  on the search state, and this door is what the **panel** presses with the phone asleep).
 *  The `📍` tile is out of the button column: one surface, one key. The phone door
 *  **opens** (it never closes); this door is the toggle the ring presses, and the closing door is
 *  the `✕` of the row. Closing keeps the typed text: closing the POI UI is not clearing a search
 *  the rider typed.
 *
 *  **The door is refused with a loaded card** ([searchSurfaceAllowed], the rider's rule): the
 *  surface is not on screen, so opening it would paint a list the rider cannot see and press. The
 *  refusal answers in the log, because a door that silently does nothing is the door the rider
 *  presses again. */
internal fun KoveState.togglePois(from: String) {
    if (poisOpen.value) {
        closePoisUi()
        KoveLog.add("map", "chips de paradas cerrada (desde $from)")
        return
    }
    val size = KoveRuntime.route.value.size
    if (SearchRules.visible(size, navRunning.value).not()) {
        KoveLog.add("map", "la carta tiene $size parada(s): la búsqueda no se abre desde $from (Vaciar la carta es la puerta)")
        return
    }
    if (layersOpen.value) layersOpen.value = false
    if (routesOpen.value) routesOpen.value = false
    poisOpen.value = true
    KoveLog.add("map", "chips de paradas abierta (desde $from)")
}

/**
 * A stop lands on the card: the **search surface goes out of the screen** (the rider's rule, see
 * [SearchRules]), and the **whole** surface goes with it — the chips row, the chip query, the typed
 * text and the results. A pill hidden with typed text in it is a debounced `SearchNearby` whose list
 * no screen paints: the list is a billable search the rider cannot see nor close, so text goes with
 * the door. The close is logged **only** when something was on screen: a route write with the search
 * closed must not print a line the rider never caused.
 */
internal fun KoveState.closeSearchForRoute(from: String) {
    val onScreen = poisOpen.value || searchChipQuery.value.isNotEmpty() ||
        KoveRuntime.searchResults.value.isNotEmpty()
    if (!onScreen) return
    clearSearchUi()
    KoveLog.add(
        "map",
        "la carta tiene ${KoveRuntime.route.value.size} parada(s): la búsqueda sale de la pantalla desde $from",
    )
}

/**
 * The door of the chips row (`✕`, `CHIPS_CLOSE`) closes the **whole** POI UI (the groups row, the lists, the chip query,
 * the results). Closing only `poisOpen` left a list of paradas with no group row to explain
 * it, and a chip query left in the pill re-fired the debounced search as free text. Typed text
 * is not a chip, so it stays. The ticked categories are **not** unticked here: a tick is a
 * billable `SearchNearby`, and closing a panel must not spend one.
 */
internal fun KoveState.closePoisUi() {
    poisOpen.value = false
    if (searchChipQuery.value.isNotEmpty()) searchQuery.value = ""
    searchChipQuery.value = ""
    KoveRuntime.searchResults.value = emptyList()
    // Todo Fase D, D3 — la lista offline sale con la UI de paradas entera (una sola mesa).
    PoiWatcher.clear()
}

/** The whole search UI goes: the groups row, the POI lists, the chip query, the typed
 *  text and the results. Only [toggleLayers] and [searchTakesPanelSlot] call it, when
 *  the panel takes the slot; the chips door keeps the typed text (see
 *  `ui/PhoneMapScreen.closePois`). */
internal fun KoveState.clearSearchUi() {
    poisOpen.value = false
    searchChipQuery.value = ""
    searchQuery.value = ""
    KoveRuntime.searchResults.value = emptyList()
    // Todo Fase D, D3 — la lista offline sale con la búsqueda entera (una sola mesa).
    PoiWatcher.clear()
}

/** The other half of the one-slot rule: a search that arrives while the layers panel is open
 *  gives the slot back to the search, and the routes block of the card goes with it (the results
 *  list, the layers panel and the rows of the card cannot share the map at once). It is called
 *  from a `LaunchedEffect` on the map screen, so it catches **every** write of the search state
 *  -- the pill, a typed query, a quick chip, the dictation -- and not only the doors that know about
 *  the panel. The bike screen keeps working: the map activity still composes while the phone
 *  sleeps, and the panel card on the TFT reads the same Flow (see `mirror/TftPanelRender.kt`). */
internal fun KoveState.searchTakesPanelSlot(from: String) {
    if (!searchSurfaceAllowed()) return
    if (!layersOpen.value && !routesOpen.value) return
    if (layersOpen.value) layersOpen.value = false
    if (routesOpen.value) routesOpen.value = false
    KoveLog.add("mando", "escape: el panel de capas y el bloque de rutas se cierran desde $from (la UI de paradas takes la slot)")
}
