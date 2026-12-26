package es.penlopjo.kovenav.ui
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue


import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.ElevationProfile
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.WeatherPlan
import es.penlopjo.kovenav.core.WeatherWatcher
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveType
import androidx.compose.ui.text.style.TextOverflow
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveScroll
import es.penlopjo.kovenav.core.TbtInfo

/**
 * **Rutas y tracks**: la pantalla única de todo lo que se hace con la ruta y sus tracks — abre la
 * búsqueda ([RoutesSearchSection]), «La ruta» (lista de paradas con ✕ e invertir y, al final,
 * sus tres puertas: calcular la tanda de rutas, navegar —que abre el mapa— y vaciar), el perfil de
 * altitud, las acciones (parar, GPX, gasolinera, simulación, términos), las
 * indicaciones, el tiempo en ruta y la biblioteca ([RoutesLibrarySection]). Sale de `PhoneUi.kt`
 * (regla dura 9: un fichero por superficie; las secciones de búsqueda y biblioteca viven en sus
 * ficheros, como las mitades de Ajustes). Cada botón se registra **sólo cuando está habilitado**: un
 * anillo sobre un botón disabled es una pulsación que no responde, y el rider lee el anillo.
 */
@Composable
internal fun PhoneUiRoutesScreen(
    form: PhoneUiForm,
    act: PhoneUiActions,
    route: List<Prediction>,
    navRunning: Boolean,
    navStatus: String,
    tbt: TbtInfo,
    stepsKeys: List<String>,
    night: Boolean,
) {
    var screen by form.screen
    var simulate by form.simulate
    var speed by form.speed
    // Las puertas vienen en [PhoneUiActions]; los nombres se quedan como la pantalla
    // los escribió, así que el código de la pantalla es el de antes, palabra por palabra.
    val onAcceptTerms = act.onAcceptTerms
    val onClearRoute = act.onClearRoute
    val onExportGpx = act.onExportGpx
    val onImportRoute = act.onImportRoute
    val onAddFuelStop = act.onAddFuelStop
    val onRemoveFromRoute = act.onRemoveFromRoute
    val onMoveWp = act.onMoveWp
    val onInvertRoute = act.onInvertRoute
    val onCalcRoute = act.onCalcRoute
    val onStartNav = act.onStartNav
    val onStopNav = act.onStopNav
    val sdkReady by KoveState.sdkReady.collectAsState()
    TopBar("Rutas y tracks", { screen = PhoneUiScreen.Main })

    // El rider pidió la búsqueda primero: crear ruta es buscar y Añadir, así que esa puerta
    // abre la pantalla y «La ruta» (la lista de paradas) queda justo debajo.
    RoutesSearchSection(form, act, night)

    Section("La ruta") {
        if (route.isEmpty()) {
            Text("Track vacío: usa la búsqueda para añadir lugares.")
        }
        // La lista de paradas de la ruta, **lazy** por la misma regla que los resultados y los
        // favoritos: dentro del `verticalScroll` de la pantalla un `forEach` compone todas las
        // filas y el anillo caminaba por filas bajo el pliegue que el rider no ve. Pedida del rider
        // 2026-12-26: las paradas **se pueden reordenar**, así que la fila recupera `▲`/`▼` con las
        // mismas claves que la carta `🛣` y la TFT (`way-up::`/`way-down::`), y `✕` quita.
        val wayState = rememberLazyListState()
        RemoteUiLazyColumn(
            RemoteUiKeys.SECTION_WAYPOINTS,
            "paradas de la ruta",
            wayState,
            rowsOf = { RemoteUiKeys.rowsOfWaypoints(route) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = KoveScroll.PAGE.dp),
            verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
        ) {
            itemsIndexed(route) { i, p ->
                val delKey = RemoteUiKeys.wayDel(p.placeId)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${i + 1}. ${p.primary}",
                        modifier = Modifier.weight(1f),
                        fontSize = KoveSp.BODY.sp,
                    )
                    // ▲/▼ intercambian con la vecina (la puerta es `RouteOps.moveWp`, con su línea
                    // de log); la flecha que solo puede no hacer nada no se pinta.
                    if (i > 0) {
                        Text(
                            "▲",
                            fontSize = KoveSp.BODY.sp,
                            color = kovePalNow().accent,
                            modifier = Modifier
                                .remoteUiTarget(RemoteUiKeys.wayUp(p.placeId), "▲ ${p.primary}", { onMoveWp(p, -1) })
                                .remoteUiRing(RemoteUiKeys.wayUp(p.placeId), KoveShape.FIELD.dp)
                                .clickable { onMoveWp(p, -1) }
                                .padding(horizontal = KoveSpace.SM.dp),
                        )
                    }
                    if (i < route.lastIndex) {
                        Text(
                            "▼",
                            fontSize = KoveSp.BODY.sp,
                            color = kovePalNow().accent,
                            modifier = Modifier
                                .remoteUiTarget(RemoteUiKeys.wayDown(p.placeId), "▼ ${p.primary}", { onMoveWp(p, 1) })
                                .remoteUiRing(RemoteUiKeys.wayDown(p.placeId), KoveShape.FIELD.dp)
                                .clickable { onMoveWp(p, 1) }
                                .padding(horizontal = KoveSpace.SM.dp),
                        )
                    }
                    OutlinedButton(
                        onClick = { onRemoveFromRoute(p) },
                        modifier = Modifier
                            .remoteUiTarget(delKey, "Quitar ${p.primary}", { onRemoveFromRoute(p) })
                            .remoteUiRing(delKey, KoveShape.FIELD.dp),
                    ) { Text("✕") }
                }
            }
        }
        Text("El último es el destino final; ▲▼ reordenan y ✕ quita la parada.", fontSize = KoveSp.META.sp)
        // Pedida del rider 2026-12-26: las filas de la tanda viven dentro de «La ruta» (no en una
        // sección propia) y «Navegar» sigue la fila elegida.
        AltRoutesRows(act)
        val canInvert = route.size > 1
        OutlinedButton(
            onClick = onInvertRoute,
            enabled = canInvert,
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (canInvert) {
                        Modifier
                            .remoteUiTarget(RemoteUiKeys.MAIN_INVERT, "Invertir orden", onInvertRoute)
                            .remoteUiRing(RemoteUiKeys.MAIN_INVERT, KoveShape.FIELD.dp)
                    } else Modifier,
                ),
        ) { Text("Invertir orden (invierte el rumbo de la lista)") }

        // El final de la ruta lleva sus tres puertas (petición del rider 2026-12-26): calcular la
        // tanda de rutas (las mismas opciones que el `Calcular` de la carta del mapa; el mapa se
        // abre con las filas que van llegando), navegar (arranca la guía y abre el mapa) y vaciar.
        // Cada una se registra **sólo cuando puede pulsarse**, la regla del anillo de esta carta.
        // Dos líneas, no tres botones en una: «Calcular ruta» con las tres palabras enteras y
        // «Navegar»/«Vaciar» debajo con su letra entera (la fila de tres los partía en «Calcut»
        // y «Naveg ar», foto 2026-12-26).
        Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
            OutlinedButton(
                onClick = onCalcRoute,
                enabled = route.isNotEmpty(),
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (route.isNotEmpty()) {
                            Modifier
                                .remoteUiTarget(
                                    RemoteUiKeys.calc(RemoteUiKeys.PREFIX_CARD), "Calcular rutas", onCalcRoute,
                                )
                                .remoteUiRing(RemoteUiKeys.calc(RemoteUiKeys.PREFIX_CARD), KoveShape.FIELD.dp)
                        } else Modifier,
                    ),
            ) { Text("Calcular ruta", maxLines = 1) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
            Button(
                onClick = { onStartNav(simulate, speed) },
                enabled = route.isNotEmpty(),
                // `Navegar` es el arranque de la guía y abre el mapa: la misma puerta que `Seguir
                // ruta` en la carta, con su clave (`card-start`).
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (route.isNotEmpty()) {
                            Modifier
                                .remoteUiTarget(
                                    RemoteUiKeys.CARD_START, "Navegar", { onStartNav(simulate, speed) },
                                )
                                .remoteUiRing(RemoteUiKeys.CARD_START, KoveShape.FIELD.dp)
                        } else Modifier,
                    ),
            ) { Text("Navegar") }
            OutlinedButton(
                onClick = onClearRoute,
                enabled = route.isNotEmpty(),
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (route.isNotEmpty()) {
                            Modifier
                                .remoteUiTarget(RemoteUiKeys.CARD_CLEAR, "Vaciar track", onClearRoute)
                                .remoteUiRing(RemoteUiKeys.CARD_CLEAR, KoveShape.FIELD.dp)
                        } else Modifier,
                    ),
            ) { Text("Vaciar") }
        }
    }

    ElevationSection()

    Section("Acciones del track") {
        // Every button registers **only when it is enabled**: a ring sitting on a
        // disabled button is a press that answers nothing, and the rider reads the
        // ring, so the ring has to be on what can be pressed.
        val canNav = route.isNotEmpty()
        Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
            OutlinedButton(
                onClick = onStopNav,
                enabled = navRunning,
                // `Parar` is the stop of the guide, the same key as the `■` tile.
                modifier = Modifier.then(
                    if (navRunning) {
                        Modifier
                            .remoteUiTarget(RemoteUiKeys.TILE_STOP, "Parar la guía", onStopNav)
                            .remoteUiRing(RemoteUiKeys.TILE_STOP, KoveShape.FIELD.dp)
                    } else Modifier,
                ),
            ) { Text("Parar") }
        }
        // `Exportar GPX` + `Importar GPX/KML` eat ≈330 dp of the ≈304 dp the card
        // leaves: on one line the last button was measured with the little width
        // that remained and its letters went down the screen one by one (the same
        // overflow of the log row). Two rows, each button in its own line.
        Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
            OutlinedButton(
                onClick = onExportGpx,
                enabled = canNav,
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (canNav) {
                            Modifier
                                .remoteUiTarget(RemoteUiKeys.MAIN_EXPORT_GPX, "Exportar GPX", onExportGpx)
                                .remoteUiRing(RemoteUiKeys.MAIN_EXPORT_GPX, KoveShape.FIELD.dp)
                        } else Modifier,
                    ),
            ) {
                Text("Exportar GPX", maxLines = 1)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
            OutlinedButton(
                onClick = onImportRoute,
                modifier = Modifier
                    .weight(1f)
                    .remoteUiTarget(RemoteUiKeys.MAIN_IMPORT_GPX, "Importar GPX/KML", onImportRoute)
                    .remoteUiRing(RemoteUiKeys.MAIN_IMPORT_GPX, KoveShape.FIELD.dp),
            ) { Text("Importar GPX/KML", maxLines = 1) }
        }
        // **Añadir gasolinera en ruta** (Todo T1.3): busca con Places alrededor del km
        // `actual + 0,6 × autonomía` e inserta la más cercana a la ruta. Se habilita sólo con track
        // (la puerta lo pide: «en ruta»), y registra su clave sólo cuando puede pulsarse (la regla
        // del anillo de esta carta: un anillo sobre un botón disabled es una pulsación que no responde).
        Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
            OutlinedButton(
                onClick = onAddFuelStop,
                enabled = canNav,
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (canNav) {
                            Modifier
                                .remoteUiTarget(RemoteUiKeys.MAIN_FUEL_STOP, "Añadir gasolinera en ruta", onAddFuelStop)
                                .remoteUiRing(RemoteUiKeys.MAIN_FUEL_STOP, KoveShape.FIELD.dp)
                        } else Modifier,
                    ),
            ) {
                Text("Añadir gasolinera en ruta", maxLines = 1)
            }
        }
        // A switch is a **toggle**: `●` writes the opposite of the value being
        // drawn, so the log line is the press the rider sees, not the value the
        // lambda captured when the row was composed.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(
                checked = simulate,
                onCheckedChange = { simulate = it },
                modifier = Modifier
                    .remoteUiTarget(RemoteUiKeys.MAIN_SIMULATE, "Simular", { simulate = !simulate })
                    .remoteUiRing(RemoteUiKeys.MAIN_SIMULATE, KoveShape.FIELD.dp),
            )
            Text("Simular (prueba sin mover la moto)", fontSize = KoveSp.BODY.sp)
        }
        if (simulate) {
            // A `Slider` cannot be dragged with the remote, so the ring on it is a
            // **step**: `●` sube 10 km/h and volta a empezar en el techo. The label
            // names the value being set, so the log says the speed the rider chose.
            Slider(
                value = speed,
                onValueChange = { speed = it },
                valueRange = 10f..120f,
                onValueChangeFinished = {},
                modifier = Modifier
                    .remoteUiTarget(RemoteUiKeys.MAIN_SPEED, "Simular a ${speed.toInt()} km/h", {
                        speed = if (speed + 10f > 120f) 10f else speed + 10f
                    })
                    .remoteUiRing(RemoteUiKeys.MAIN_SPEED, KoveShape.FIELD.dp),
            )
            Text(
                "Velocidad simulada: ${speed.toInt()} km/h · ● sube 10 km/h y volta a empezar",
                fontSize = KoveSp.BODY.sp,
            )
        }
        // Pedida del rider 2026-12-26: fuera el botón cuando el navigator ya llegó listo (los
        // términos están dados); la puerta solo se pinta mientras tiene objeto.
        if (!sdkReady) {
            OutlinedButton(
                onClick = onAcceptTerms,
                modifier = Modifier
                    .remoteUiTarget(RemoteUiKeys.MAIN_ACCEPT_TERMS, "Aceptar términos del SDK", onAcceptTerms)
                    .remoteUiRing(RemoteUiKeys.MAIN_ACCEPT_TERMS, KoveShape.FIELD.dp),
            ) { Text("Aceptar términos Navigation SDK") }
        }
    }

    Section("Indicaciones") {
        Text(navStatus, fontWeight = FontWeight.Bold)
        Text(tbtLine(tbt.distanceToStepMeters, tbt.road, tbt.remainingMeters, tbt.remainingSeconds))
        if (stepsKeys.isNotEmpty()) {
            Text("Claves del SDK: ${stepsKeys.joinToString()}", fontSize = KoveSp.META.sp)
        }
    }

    WeatherRouteSection()

    RoutesLibrarySection(form, act, night, route)
}

/**
 * Todo T1.4 (receta D, ver D8 en `Todo.md`): la seccion **Tiempo en ruta** de la gestion de tracks.
 *
 * A demanda: el [LaunchedEffect] pide el tiempo al abrir la pantalla (no se dispara solo al iniciar
 * ruta); la caché de 30 min de `WeatherClient` evita gastar peticiones al reabrir dentro del TTL.
 * Pinta el **mismo** Flow que la línea de aviso de la carta (`WeatherWatcher.weather`, norma dura 3):
 * cada punto con su km, su hora de paso local y sus amenazas (lluvia/viento/frío/tormenta), o «sin
 * avisos». Sin ruta, sin velocidad o sin red dice «sin dato», no inventa. El pie de atribución
 * (Open-Meteo, receta D.d) va **siempre** visible, no solo en el error.
 *
 * Es solo móvil (el menú no lo pinta la TFT), así que **no registra clave de anillo** (norma dura 2:
 * una superficie de solo lectura no produce clave, y el panel nunca pinta el menú).
 */
/** La razón que dejó el watcher (core, las palabras del log) con la primera letra mayúscula; el
 *  pie de la sección si no hubo razón. El rider lee el porqué, no un «sin dato» ciego. */
private fun riderLine(why: String, fallback: String): String =
    if (why.isBlank()) fallback else why.replaceFirstChar { it.uppercase() }

/** El «sin dato» por falta de velocidad es la puerta de la carta: se dice con el botón que lo
 *  arregla, para que el rider sepa qué pulsar (pedida del rider 2026-12-26). */
private fun noDataLine(why: String): String = when {
    why.startsWith("sin velocidad") ->
        "Sin ruta calculada: pulsa «Calcular ruta» para estimar la hora de paso."
    else -> riderLine(why, "Sin dato del tiempo.")
}

/**
 * Las filas de la tanda dentro de «La ruta» ([RouteFamily.rowsOf], la MISMA mesa que pinta la
 * carta 🛣 y la TFT): fila = km · min · curvidad · tipo, `●` en la elegida. Pedida del rider el
 * 2026-12-26: «Calcular» no se va al mapa; tocar una fila la elige aquí (la misma puerta y la
 * misma clave que la carta, `card/alt::<n>`), y el tiempo y el perfil siguen esa carretera.
 * Sin filas calculadas no se pinta nada: sin calcular, nada que decir.
 */
@Composable
internal fun AltRoutesRows(act: PhoneUiActions) {
    val legal by KoveState.legalPathsOnly.collectAsState()
    val variants by KoveState.routeVariants.collectAsState()
    val plan by KoveState.osmPlan.collectAsState()
    val selected by KoveState.selectedRow.collectAsState()
    val rows = RouteFamily.rowsOf(legal, variants, plan, selected)
    if (rows.isEmpty()) return
    Text("Rutas calculadas", fontSize = KoveSp.META.sp)
    // Lazy por la regla de las listas dentro del `verticalScroll` de la pantalla.
    val altState = rememberLazyListState()
    RemoteUiLazyColumn(
            RemoteUiKeys.sectionVariants(RemoteUiKeys.PREFIX_CARD),
            "filas de ruta",
            altState,
            rowsOf = { RemoteUiKeys.rowsOfAlts(RemoteUiKeys.PREFIX_CARD, rows) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = KoveScroll.PAGE.dp),
        ) {
            itemsIndexed(rows) { i, r ->
                val altId = RemoteUiKeys.altRow(RemoteUiKeys.PREFIX_CARD, r.index)
                val score = RouteFamily.curvinessSuffix(r.curviness)
                val label = "${r.km} km · ${r.min} min$score · ${r.label}"
                Row(
                    modifier = Modifier
                        .remoteUiTarget(altId, (if (r.active) "● " else "") + label, { act.onPickRoute(i) })
                        .fillMaxWidth()
                        .remoteUiRing(altId, KoveShape.ACTION.dp)
                        .clickable { act.onPickRoute(i) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        (if (r.active) "● " else "") + label,
                        style = KoveType.bodyBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
}

@Composable
internal fun WeatherRouteSection() {
    val status by WeatherWatcher.status.collectAsState()
    val points by WeatherWatcher.weather.collectAsState()
    val why by WeatherWatcher.why.collectAsState()
    // «Al mostrarse» de verdad (fix del rider 2026-12-26): al volver del mapa la composición se
    // conserva y un LaunchedEffect(Unit) no se relanza, así que la sección se quedaba con el
    // estado viejo («sin ruta») aunque la carta ya tuviera variantes. repeatOnLifecycle(RESUMED)
    // relanza la carga en cada vuelta, que es cuando el rider ha calculado la ruta.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { WeatherWatcher.load() }
    }
    // La carretera cambió (la tanda llegó, o el rider tocó otra fila): la previsión anterior
    // describe otra carretera, así que se pide de nuevo aunque el caché siga caliente.
    val env by KoveState.routeEnvelope.collectAsState()
    val picked by KoveState.selectedRow.collectAsState()
    LaunchedEffect(env, picked) {
        WeatherWatcher.load(force = true)
    }
    Section("Tiempo en ruta") {
        when (status) {
            WeatherWatcher.LoadState.IDLE, WeatherWatcher.LoadState.LOADING ->
                Text("Pidiendo el tiempo…", fontSize = KoveSp.BODY.sp)
            WeatherWatcher.LoadState.NO_ROUTE ->
                Text(riderLine(why, "Sin ruta: no hay tiempo que pedir."), fontSize = KoveSp.BODY.sp)
            WeatherWatcher.LoadState.NO_DATA ->
                Text(noDataLine(why), fontSize = KoveSp.BODY.sp)
            WeatherWatcher.LoadState.OK -> {
                if (points.isEmpty()) {
                    Text("Sin avisos por delante.", fontSize = KoveSp.BODY.sp)
                } else {
                    points.forEach { w ->
                        // La línea la genera core (`WeatherPlan.routeLine`): km · hora · temperatura
                        // · condición (niebla, lluvia…) y las amenazas que la condición no diga ya.
                        Text(WeatherPlan.routeLine(w), fontSize = KoveSp.BODY.sp)
                    }
                }
            }
        }
        // Atribución (receta D.d): siempre visible, no solo cuando hay datos.
        Text(
            "Tiempo por Open-Meteo · open-meteo.com · CC-BY 4.0",
            fontSize = KoveSp.META.sp,
        )
    }
}

/** Todo T3.1: el perfil de altitud de la ruta — gráfica y desnivel. El dato llega
 *  hecho de [KoveRuntime.elevationProfile] (lo calcula [es.penlopjo.kovenav.core.ElevationWatcher]
 *  cuando cambia la ruta: desde el `<ele>` del GPX o, si falta, de Valhalla `/height`).
 *  Superficie de solo lectura: no registra clave de anillo (norma dura 2). Mientras no hay nada
 *  o el servidor calcula, la pantalla lo dice con palabras — nunca una gráfica inventada. */
@Composable
private fun ElevationSection() {
    val profile by KoveRuntime.elevationProfile.collectAsState()
    val busy by KoveRuntime.elevationBusy.collectAsState()
    // Pedida del rider 2026-12-26: el perfil dice de qué carretera sale, colgando de la fila
    // elegida (el mismo estado que pinta las filas y pide el tiempo).
    val legal by KoveState.legalPathsOnly.collectAsState()
    val variants by KoveState.routeVariants.collectAsState()
    val plan by KoveState.osmPlan.collectAsState()
    val selected by KoveState.selectedRow.collectAsState()
    val picked = RouteFamily.rowsOf(legal, variants, plan, selected).firstOrNull { it.index == selected }
    Section("Perfil de altitud") {
        val p = profile
        if (p == null) {
            Text(
                text = if (busy) {
                    "Calculando el perfil…"
                } else {
                    "Sin ruta dibujada: pulsa «Calcular ruta» y el perfil sale de la ruta elegida."
                },
                color = kovePalNow().soft,
                fontSize = KoveSp.BODY.sp,
            )
        } else {
            Text(
                text = if (picked != null) {
                    "De la ruta elegida: ${picked.km} km · ${picked.label}"
                } else {
                    "Del trazado de la ruta"
                },
                color = kovePalNow().soft,
                fontSize = KoveSp.META.sp,
            )
            ElevationGraph(p, Modifier.fillMaxWidth().height(120.dp))
            val maxM = p.samples.maxOf { it.meters }
            Text(
                text = "Sube %.0f m · baja %.0f m · máximo %.0f m"
                    .format(p.ascentM, p.descentM, maxM),
                color = kovePalNow().ink,
                fontSize = KoveSp.BODY.sp,
            )
        }
    }
}

/** La gráfica: altitud contra km acumulados. Dibujo puro — la regla ([ElevationProfile]) ya
 *  redujo los puntos y contó el desnivel; la gráfica pinta lo que recibe. Línea cian y relleno
 *  al 20 % de cian (`accent`/`accentSoft` de la paleta): un color en los dos modos (norma dura
 *  1: sin literales). */
@Composable
private fun ElevationGraph(p: ElevationProfile.Profile, modifier: Modifier = Modifier) {
    val pal = kovePalNow()
    Canvas(modifier) {
        val s = p.samples
        if (s.size < 2) return@Canvas
        val minM = s.minOf { it.meters }
        val maxM = s.maxOf { it.meters }
        val spanM = (maxM - minM).coerceAtLeast(1.0)
        val maxKm = s.last().km.coerceAtLeast(0.001)
        val x = { km: Double -> (km / maxKm * size.width).toFloat() }
        val y = { m: Double -> (size.height - ((m - minM) / spanM * size.height)).toFloat() }
        val line = Path().apply {
            moveTo(x(s[0].km), y(s[0].meters))
            for (i in 1 until s.size) lineTo(x(s[i].km), y(s[i].meters))
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(x(s.last().km), size.height)
            lineTo(x(s[0].km), size.height)
            close()
        }
        drawPath(fill, pal.accentSoft)
        drawPath(line, pal.accent, style = Stroke(width = 2.dp.toPx()))
    }
}

