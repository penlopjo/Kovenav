package es.penlopjo.kovenav.ui
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue


import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.ElevationProfile
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.WeatherPlan
import es.penlopjo.kovenav.core.WeatherWatcher
import es.penlopjo.kovenav.core.weatherThreatLabel
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveScroll
import es.penlopjo.kovenav.core.TbtInfo

/**
 * **Rutas y tracks**: la pantalla única de todo lo que se hace con la ruta y sus tracks —
 * «La ruta» (lista de paradas con ↑↓✕ e invertir), el perfil de altitud, las acciones (navegar,
 * parar, vaciar, GPX, gasolinera, simulación, términos), las indicaciones, el tiempo en ruta, la
 * búsqueda ([RoutesSearchSection]) y la biblioteca ([RoutesLibrarySection]). Sale de `PhoneUi.kt`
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
    val onMoveUp = act.onMoveUp
    val onMoveDown = act.onMoveDown
    val onInvertRoute = act.onInvertRoute
    val onShowMap = act.onShowMap
    val onStartNav = act.onStartNav
    val onStopNav = act.onStopNav
    TopBar("Rutas y tracks", { screen = PhoneUiScreen.Main })

    Section("La ruta") {
        if (route.isEmpty()) {
            Text("Track vacío: usa la búsqueda para añadir lugares.")
        }
        // La lista de paradas de la ruta, **lazy** por la misma regla que los resultados y los
        // favoritos: dentro del `verticalScroll` de la pantalla un `forEach` compone todas las
        // filas y el anillo caminaba por filas bajo el pliegue que el rider no ve. Las flechas se
        // registran **sólo cuando están habilitadas** (la primera fila no tiene `↑`, la última no
        // `↓`): `rowsOfWaypoints` describe la fila como se pinta, y un anillo sobre una flecha
        // disabled pisaría nada. ↑ ↓ ordenan, ✕ quita; el rumbo de la lista se invierte abajo.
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
                val upKey = RemoteUiKeys.wayUp(p.placeId)
                val downKey = RemoteUiKeys.wayDown(p.placeId)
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
                    OutlinedButton(
                        onClick = { onMoveUp(p) },
                        enabled = i > 0,
                        modifier = if (i > 0) {
                            Modifier
                                .remoteUiTarget(upKey, "Subir ${p.primary}", { onMoveUp(p) })
                                .remoteUiRing(upKey, KoveShape.FIELD.dp)
                        } else Modifier,
                    ) { Text("↑") }
                    OutlinedButton(
                        onClick = { onMoveDown(p) },
                        enabled = i < route.lastIndex,
                        modifier = if (i < route.lastIndex) {
                            Modifier
                                .remoteUiTarget(downKey, "Bajar ${p.primary}", { onMoveDown(p) })
                                .remoteUiRing(downKey, KoveShape.FIELD.dp)
                        } else Modifier,
                    ) { Text("↓") }
                    OutlinedButton(
                        onClick = { onRemoveFromRoute(p) },
                        modifier = Modifier
                            .remoteUiTarget(delKey, "Quitar ${p.primary}", { onRemoveFromRoute(p) })
                            .remoteUiRing(delKey, KoveShape.FIELD.dp),
                    ) { Text("✕") }
                }
            }
        }
        RemoteUiScrollHint(wayState, night, "paradas")
        Text("El último es el destino final; ↑ ↓ ordenan, ✕ quita.", fontSize = KoveSp.META.sp)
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
    }

    ElevationSection()

    Section("Acciones del track") {
        // Every button registers **only when it is enabled**: a ring sitting on a
        // disabled button is a press that answers nothing, and the rider reads the
        // ring, so the ring has to be on what can be pressed.
        val canNav = route.isNotEmpty()
        val navAction: () -> Unit = { onStartNav(simulate, speed) }
        Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
            Button(
                onClick = navAction,
                enabled = canNav,
                // `Navegar` is the start of the guide, the same control as `Seguir
                // ruta` in the card, so the same key (`card-start`).
                modifier = Modifier.then(
                    if (canNav) {
                        Modifier
                            .remoteUiTarget(RemoteUiKeys.CARD_START, "Navegar", navAction)
                            .remoteUiRing(RemoteUiKeys.CARD_START, KoveShape.FIELD.dp)
                    } else Modifier,
                ),
            ) {
                Text("Navegar")
            }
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
            OutlinedButton(
                onClick = onClearRoute,
                modifier = Modifier
                    .remoteUiTarget(RemoteUiKeys.CARD_CLEAR, "Vaciar track", onClearRoute)
                    .remoteUiRing(RemoteUiKeys.CARD_CLEAR, KoveShape.FIELD.dp),
            ) { Text("Vaciar") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
            OutlinedButton(
                onClick = onShowMap,
                modifier = Modifier
                    .weight(1f)
                    .remoteUiTarget(RemoteUiKeys.MAIN_SHOW_MAP, "Ver mapa en el teléfono", onShowMap)
                    .remoteUiRing(RemoteUiKeys.MAIN_SHOW_MAP, KoveShape.FIELD.dp),
            ) {
                Text("Ver mapa en el teléfono", maxLines = 1)
            }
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
        OutlinedButton(
            onClick = onAcceptTerms,
            modifier = Modifier
                .remoteUiTarget(RemoteUiKeys.MAIN_ACCEPT_TERMS, "Aceptar términos del SDK", onAcceptTerms)
                .remoteUiRing(RemoteUiKeys.MAIN_ACCEPT_TERMS, KoveShape.FIELD.dp),
        ) { Text("Aceptar términos Navigation SDK") }
    }

    Section("Indicaciones") {
        Text(navStatus, fontWeight = FontWeight.Bold)
        Text(tbtLine(tbt.distanceToStepMeters, tbt.road, tbt.remainingMeters, tbt.remainingSeconds))
        if (stepsKeys.isNotEmpty()) {
            Text("Claves del SDK: ${stepsKeys.joinToString()}", fontSize = KoveSp.META.sp)
        }
    }

    WeatherRouteSection()

    RoutesSearchSection(form, act, night)
    Section("Buscar en Wikiloc") {
        Text(
            "Abre Wikiloc en Chrome, donde sí entra tu usuario. La descarga del track no se " +
                "puede automatizar desde aquí: cuando tengas el GPX a mano, usa «Importar GPX/KML».",
            fontSize = KoveSp.META.sp,
        )
        val context = LocalContext.current
        val openWikiloc = { openWikilocInChrome(context) }
        OutlinedButton(
            onClick = openWikiloc,
            modifier = Modifier
                .remoteUiTarget(RemoteUiKeys.WIK_OPEN, "Buscar en Wikiloc", openWikiloc)
                .remoteUiRing(RemoteUiKeys.WIK_OPEN, KoveShape.FIELD.dp),
        ) { Text("Abrir Wikiloc") }
    }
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
@Composable
internal fun WeatherRouteSection() {
    val status by WeatherWatcher.status.collectAsState()
    val points by WeatherWatcher.weather.collectAsState()
    LaunchedEffect(Unit) { WeatherWatcher.load() }
    Section("Tiempo en ruta") {
        when (status) {
            WeatherWatcher.LoadState.IDLE, WeatherWatcher.LoadState.LOADING ->
                Text("Pidiendo el tiempo…", fontSize = KoveSp.BODY.sp)
            WeatherWatcher.LoadState.NO_ROUTE ->
                Text("Sin ruta: no hay tiempo que pedir.", fontSize = KoveSp.BODY.sp)
            WeatherWatcher.LoadState.NO_DATA ->
                Text("Sin dato del tiempo.", fontSize = KoveSp.BODY.sp)
            WeatherWatcher.LoadState.OK -> {
                if (points.isEmpty()) {
                    Text("Sin avisos por delante.", fontSize = KoveSp.BODY.sp)
                } else {
                    points.forEach { w ->
                        val threats = w.threats.joinToString(", ") { weatherThreatLabel(it) }
                        Text(
                            "km ${w.km.toInt()} · ${WeatherPlan.hhmm(w.passTimeMs)} · " +
                                (if (threats.isEmpty()) "sin avisos" else threats),
                            fontSize = KoveSp.BODY.sp,
                        )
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
    Section("Perfil de altitud") {
        val p = profile
        if (p == null) {
            Text(
                text = if (busy) {
                    "Calculando el perfil…"
                } else {
                    "El perfil se calcula al añadir paradas a la ruta."
                },
                color = kovePalNow().soft,
                fontSize = KoveSp.BODY.sp,
            )
        } else {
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

/** La home de Wikiloc, que abre la puerta de la sección. */
private const val WIKILO_HOME = "https://es.wikiloc.com/"

/**
 * **Buscar en Wikiloc** (T4.3): la puerta abre Wikiloc en un Chrome Custom Tab — el Chrome de
 * verdad, donde el login de Google funciona y la sesión queda. La webview se probó el 2026-12-26
 * y Wikiloc no la soporta: Google bloquea el sign-in embebido, el overlay de búsqueda no acepta
 * texto y la descarga se cede a la app de Wikiloc; no existe descarga automatizable desde un
 * navegador embebido (docs/wikiloc.md). Una línea de log por puerta (regla dura 5).
 */
internal fun openWikilocInChrome(context: android.content.Context) {
    KoveLog.add("wikiloc", "se abre Wikiloc en Chrome")
    CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(WIKILO_HOME))
}
