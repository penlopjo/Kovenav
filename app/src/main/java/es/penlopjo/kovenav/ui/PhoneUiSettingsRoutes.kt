package es.penlopjo.kovenav.ui
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue


import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.Telemetry
import es.penlopjo.kovenav.core.TripWatcher
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.MirrorFrame
import es.penlopjo.kovenav.core.MirrorPathGate
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.TftPreview
import es.penlopjo.kovenav.core.RouteType
import es.penlopjo.kovenav.ui.theme.KovePanelAlpha
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveScroll
import es.penlopjo.kovenav.ui.kovePalNow

/**
 * **Ajustes**, la mitad de las reglas: `Tipo de ruta`, la familia **Rutas solo por caminos legales**,
 * la carta de telemetría (`Bat` `Aut` `Comb`), el tick de POI de la línea de la izquierda, la
 * transparencia de las cartas, el encaje del espejo y el preview del frame pintado. Sale de
 * `PhoneUi.kt` (regla dura 9).
 *
 * El orden de las cartas es el orden en que el rider guía: **primero lo que calcula la ruta** (tipo,
 * caminos), **después lo que se pinta en el mapa** (telemetría, POI de la línea, transparencia),
 * **después el espejo** (encaje), y **el preview al final** de la mitad, justo antes del registro y
 * las atribuciones (`PhoneUiSettingsTail`).
 *
 * Cada carta lleva **la línea del estado** (la que cambia cuando el estado cambia) y **ninguna letra
 * de resumen**: la explicación de la puerta está en el código y en `docs/`. La leyenda de la tabla de
 * vías, los topes del raíl y las posiciones de CartoDroid se quedan en el código: con guantes se leen
 * las filas, no la paragraphs.
 *
 * Las familias de filas son puertas **de teléfono**: la forma Ajustes no se espeja, así que la clave
 * lleva el prefijo `ajustes/` de `RemoteUiKeys` y `tools/ring-keys.ps1` no escanea estos ficheros.
 * Las filas de un `Column` con `verticalScroll` tienen que ir en una `RemoteUiLazyColumn`: un
 * `Column` compone filas fuera del pliegue que entrarían en el anillo sin estar dibujadas.
 */
@Composable
internal fun PhoneUiSettingsRoutesScreen(
    form: PhoneUiForm,
    act: PhoneUiActions,
    night: Boolean,
) {
    var screen by form.screen
    // Las puertas vienen en [PhoneUiActions]; los nombres se quedan como la pantalla
    // los escribió, así que el código de la pantalla es el de antes, palabra por palabra.
    val onLegalPaths = act.onLegalPaths
    val onLinePoi = act.onLinePoi
    val onPanelAlpha = act.onPanelAlpha
    val onRouteType = act.onRouteType
    val onShowAlt = act.onShowAlt
    val onTelemetry = act.onTelemetry
    val onTftPreview = act.onTftPreview
    val onMirrorMode = act.onMirrorMode
    Section("Tipo de ruta") {
        // El bloque de una sola opción: las 4 rutas excluyentes del SDK (ver [RouteType]),
        // que sustituyen a los chips `Moto`, `Sin autovías`, `Sin peajes` y `Alternativas`
        // de la carta de ruta. El tipo elegido va a las
        // `RoutingOptions` de `setDestinations`, y el mapa recolecta el Flow y recompute
        // la ruta guiada, así que una elección a pie de ruta se aplica en el primer
        // segundo. `Moto` no está: el modo `TWO_WHEELER` del SDK responde
        // `NO_ROUTE_FOUND` fuera de EE. UU., y esta app rueda en España.
        //
        // Es una `RemoteUiLazyColumn` con sus filas: la forma Ajustes es un `Column` con
        // `verticalScroll`, y un `Column` compone filas fuera del pliegue que entrarían
        // en el anillo sin estar dibujadas (el mismo hueco P2 que cerró `SECTION_LAYERS`).
        // La clave de la fila es el `key` del tipo, no su label: el label es la frase que
        // el rider lee, y una clave de frase se pierde cuando se escribe la frase.
        val routeType by KoveState.routeType.collectAsState()
        val showAltRoutes by KoveState.showAltRoutes.collectAsState()
        val legalPaths by KoveState.legalPathsOnly.collectAsState()
        // Las 4 opciones son mandos del SDK (`avoidHighways` / `avoidTolls`): con la familia
        // OFFROAD el servidor público las ignora, así que la fila se pinta en tinta suave y
        // `onRouteType` escribe la razón en el log. Una fila que se pinta activa y no pide
        // nada es una mentira, y la tinta suave es la regla del repo: la letra se apaga, la
        // clave sigue registrada.
        val typesEnabled = RouteFamily.typesEnabled(legalPaths)
        val typeState = rememberLazyListState()
        RemoteUiLazyColumn(
            RemoteUiKeys.SECTION_ROUTE_TYPE,
            "tipo de ruta",
            typeState,
            rowsOf = { RemoteUiKeys.rowsOfRouteTypes() },
            modifier = Modifier.heightIn(max = KoveScroll.WAYPOINTS.dp),
            verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
        ) {
            items(RouteType.values()) { t ->
                val key = RemoteUiKeys.settingsRouteType(t)
                Row(
                    modifier = Modifier
                        .remoteUiTarget(key, t.label, { onRouteType(t) })
                        .fillMaxWidth()
                        .remoteUiRing(key, KoveShape.ACTION.dp)
                        .clickable { onRouteType(t) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        t.label,
                        fontSize = KoveSp.BODY.sp,
                        fontWeight = if (t == routeType) FontWeight.Bold else FontWeight.Normal,
                        color = if (typesEnabled) Color.Unspecified else kovePalNow().soft,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    // `✓` es la opción que la forma tiene puesta; tocar otra la mueve, y
                    // la exclusión vive en el Flow, no en la fila (la TFT y el mapa leen
                    // la misma clave).
                    Text(if (t == routeType) "✓" else "", fontSize = KoveSp.BODY.sp)
                }
            }
        }
        RemoteUiScrollHint(typeState, night, "tipo de ruta")
        // El interruptor del SDK, su propia fila dentro del bloque: pinta las líneas
        // grises del mapa, no es un tipo de ruta, así que no es una de las cuatro.
        val altKey = RemoteUiKeys.SETTINGS_ALT_ROUTES
        Row(
            modifier = Modifier
                .remoteUiTarget(altKey, "Alternativas (líneas grises)", { onShowAlt(!showAltRoutes) })
                .fillMaxWidth()
                .remoteUiRing(altKey, KoveShape.ACTION.dp)
                .clickable { onShowAlt(!showAltRoutes) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Alternativas (pintar líneas grises)",
                fontSize = KoveSp.BODY.sp,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Text(if (showAltRoutes) "✓" else "", fontSize = KoveSp.BODY.sp)
        }
        // La única letra de la carta es la del estado: con OFFROAD las 4 filas están apagadas y el
        // rider tiene que leer la razón en la carta, no en el log.
        if (!typesEnabled) {
            Text(
                "desactivadas: ${RouteFamily.reasonDisabled(legalPaths)}",
                fontSize = KoveSp.META.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
    Section("Rutas solo por caminos legales") {
        // La familia de rutas es la regla del rider: la carretera de carriles va a Google
        // Maps, la carretera con caminos va al router. El interruptor es una sola fila, y la
        // tabla de vías (`RouteFamily`) es la que decide qué vía es legal para una moto: la
        // leyenda entera está en el código y en `docs/osm-routes.md`, y la carta sólo dice el
        // estado (la familia elegida y el router que lo contesta), porque el rider lleva la ley
        // y no necesita leerla en el manillar. La forma Ajustes no se espeja, así que la clave
        // es de teléfono (`ring-keys.ps1` la lista como hueco de teléfono): el rider de la bici
        // guía con la fila que el teléfono dejó, y la carta pintada lee la misma fila.
        val legalPaths by KoveState.legalPathsOnly.collectAsState()
        val osmHost by KoveState.osmRouterHost.collectAsState()
        val legalKey = RemoteUiKeys.SETTINGS_LEGAL_PATHS
        Row(
            modifier = Modifier
                .remoteUiTarget(legalKey, "Rutas solo por caminos legales", { onLegalPaths(!legalPaths) })
                .fillMaxWidth()
                .remoteUiRing(legalKey, KoveShape.ACTION.dp)
                .clickable { onLegalPaths(!legalPaths) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Rutas solo por caminos legales",
                fontSize = KoveSp.BODY.sp,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Text(if (legalPaths) "✓" else "", fontSize = KoveSp.BODY.sp)
        }
        Text(
            RouteFamily.labelOf(legalPaths),
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            "router: $osmHost",
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
    Section("Telemetría") {
        // **La carta de telemetría** (A35, la petición del rider del 2026-11-27): `Bat`, `Aut`, `Comb`,
        // pegada al **borde de abajo a la izquierda** del mapa, y la carta de ruta apilada encima. La
        // regla de qué filas se pintan vive en `core/Telemetry.kt` (norma dura 3), y la pintan las dos
        // superficies. La carta es **superficie de solo lectura**: no registra clave de anillo (norma
        // dura 2, el precedente es la **línea de progreso**). La forma Ajustes no se espeja, así que la
        // clave es de teléfono, y `tools/ring-keys.ps1` no escanea este archivo.
        val flags = KoveState.telemetryFlags.collectAsState().value
        Telemetry.ROWS.forEach { (flag, label) ->
            val key = RemoteUiKeys.settingsTelemetry(flag)
            val on = flag in flags
            Row(
                modifier = Modifier
                    .remoteUiTarget(key, label, { onTelemetry(flag, !on) })
                    .fillMaxWidth()
                    .remoteUiRing(key, KoveShape.ACTION.dp)
                    .clickable { onTelemetry(flag, !on) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    label,
                    fontSize = KoveSp.BODY.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                Text(if (on) "✓" else "", fontSize = KoveSp.BODY.sp)
            }
        }
        // **Reiniciar los parciales** (Todo T2.1): una puerta, sólo teléfono (esta forma no se
        // espeja). `TripWatcher.resetAll()` escribe la línea de log (norma dura 5); los valores son
        // los mismos Flows que pintan la carta y la TFT (norma dura 3).
        val kmA = TripWatcher.kmA.collectAsState().value
        val kmB = TripWatcher.kmB.collectAsState().value
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { TripWatcher.resetAll() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Reiniciar parciales A/B",
                fontSize = KoveSp.BODY.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${Telemetry.partialLabel(kmA)} · ${Telemetry.partialLabel(kmB)}",
                fontSize = KoveSp.META.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
        Text(
            Telemetry.stateLine(flags),
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
    Section("POI en la línea de ruta") {
        // Las filas de la **línea de la izquierda** ([RouteLine], `ui/PhoneRouteLine.kt`): la
        // línea se llena con la ruta y pinta las marcas que caen al lado de la carretera, con
        // lo que **queda** hasta ellas. Tickar una categoría escribe `roadPoiCats`, el mismo
        // Flow que manda la búsqueda del corredor (`RoadPois.refresh`, un `SearchNearby` por
        // círculo) y lo que la línea pinta: no hay un segundo Flow ni una segunda clave de
        // prefs. Las paradas y el destino **siempre** se pintan: son la ruta, no un tipo de
        // POI. La línea es **read-only**: no registra clave, y la puerta del aviso de radar
        // sigue siendo `📷` de las capas (`LAYERS_RADAR_WATCH`). La forma Ajustes no se espeja,
        // así que la clave es de teléfono, y `tools/ring-keys.ps1` no escanea este archivo.
        //
        // Los topes del raíl (la banda de lo que se ve desde el manillar, el tope de marcas, el
        // filtro del corredor) son reglas del código y de `docs/route-line.md`: la carta dice
        // **qué categorías están on**, que es lo que el rider cambia.
        val poiKinds = KoveRuntime.roadPoiCats.collectAsState().value
        val lineState = rememberLazyListState()
        RemoteUiLazyColumn(
            RemoteUiKeys.SECTION_LINE_POI,
            "poi de la línea",
            lineState,
            rowsOf = { RemoteUiKeys.rowsOfLinePoi() },
            modifier = Modifier.heightIn(max = KoveScroll.PAGE.dp),
            verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
        ) {
            items(RoadPois.CATS) { cat ->
                val key = RemoteUiKeys.settingsLinePoi(cat.key)
                val on = cat.key in poiKinds
                Row(
                    modifier = Modifier
                        .remoteUiTarget(key, cat.label, { onLinePoi(cat.key, !on) })
                        .fillMaxWidth()
                        .remoteUiRing(key, KoveShape.ACTION.dp)
                        .clickable { onLinePoi(cat.key, !on) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${cat.icon} ${cat.label}",
                        fontSize = KoveSp.BODY.sp,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    Text(if (on) "✓" else "", fontSize = KoveSp.BODY.sp)
                }
            }
        }
        RemoteUiScrollHint(lineState, night, "poi de la línea")
        Text(
            RouteLine.kindsLabel(poiKinds),
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
    Section("Transparencia de las cartas") {
        // Las superficies que van encima del mapa (la píldora, la carta de ruta, los tiles, los
        // chips, la carta del radar, la tira de progreso) son **una** mesa: el alfa vive en
        // `KovePanelAlpha` + `KoveState.panelTransparency`, leído por el móvil (`panelFill`) y por
        // la TFT (`kovePalInt`), así que un control que solo moviera la carta del móvil sería una
        // carta opaca para el rider que la lee en la moto. El percent es el **cuerpo que se quita**,
        // no una escala sobre la translucencia de la mesa: **0 % es la carta opaca**, y las dos
        // cartas de CartoDroid (el HUD `#7000` de día, el panel `#222222` al 80 % de noche) son
        // **posiciones del slider** (56 % y 20 %), no el estado 0. El slider arrastra con el dedo
        // del rider; el mando no arrastra, así que `●` es la puerta de **un paso**: sube 10 % y, al
        // techo, vuelve a 0. Solo el **fill** de la carta se mueve: las letras, la hairline, el
        // anillo y los acentos (cyan, yellow, red) no desvaneen, porque una carta que desvanece sus
        // letras es una carta que el rider no puede leer a 60 km/h.
        val alpha by KoveState.panelTransparency.collectAsState()
        val alphaKey = RemoteUiKeys.SETTINGS_PANEL_ALPHA
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Transparencia de las cartas",
                fontSize = KoveSp.BODY.sp,
                modifier = Modifier.weight(1f),
            )
            Text("$alpha %", fontSize = KoveSp.BODY.sp, color = kovePalNow().accent)
        }
        Slider(
            value = alpha.toFloat(),
            onValueChange = { onPanelAlpha(it.toInt()) },
            valueRange = 0f..KovePanelAlpha.MAX.toFloat(),
            steps = KovePanelAlpha.MAX / KovePanelAlpha.STEP - 1,
            modifier = Modifier
                .remoteUiTarget(
                    alphaKey,
                    "Transparencia $alpha %",
                    { onPanelAlpha(KovePanelAlpha.stepUp(alpha)) },
                )
                .remoteUiRing(alphaKey, KoveShape.FIELD.dp),
        )
    }
    Section("Franjas del mapa propio de la TFT") {
        TftInsetControls()
    }
    Section("Tamaño del mapa SDK en la TFT") {
        TftSdkScaleControl()
    }
    Section("Encaje del espejo en la TFT") {
        // El modo es del rider; el camino pintado/espejo lo decide el servicio.
        // La lista perezosa registra sólo las filas visibles en el anillo.
        val mode by KoveState.mirrorMode.collectAsState()
        val modeState = rememberLazyListState()
        RemoteUiLazyColumn(
            RemoteUiKeys.SECTION_MIRROR_MODE,
            "modo de encajar",
            modeState,
            rowsOf = { RemoteUiKeys.rowsOfMirrorMode() },
            modifier = Modifier.heightIn(max = KoveScroll.PAGE.dp),
            verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
        ) {
            items(MirrorFrame.modes) { m ->
                val key = RemoteUiKeys.settingsMirrorMode(m)
                Row(
                    modifier = Modifier
                        .remoteUiTarget(key, MirrorFrame.labelOf(m), { onMirrorMode(m) })
                        .fillMaxWidth()
                        .remoteUiRing(key, KoveShape.ACTION.dp)
                        .clickable { onMirrorMode(m) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        MirrorFrame.labelOf(m),
                        fontSize = KoveSp.BODY.sp,
                        fontWeight = if (m == mode) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    Text(if (m == mode) "✓" else "", fontSize = KoveSp.BODY.sp)
                }
            }
        }
        RemoteUiScrollHint(modeState, night, "modo de encajar")
        Text(MirrorPathGate.modeLine(mode), fontSize = KoveSp.META.sp, fontFamily = FontFamily.Monospace)
        MirrorMarginControls(act.onMirrorMargins)
    }
    Section("Preview de la TFT") {
        // El bolsillo no puede ver el frame que entra al encoder: con el móvil encendido la Kove
        // espeja la pantalla del teléfono, así que la pantalla del teléfono **ya es** el preview
        // de esa vía, y con el móvil apagado el pintado compone el frame en la sombra. El box
        // pinta la **misma** fuente del encoder (el bitmap de `TftFrameSource.compose`), copiada
        // a media resolución y cada 10 frames, nunca un segundo dibujado, y la línea de estado es
        // la cadena que lee el log de campo, no un texto inventado. La fila es puerta sólo del
        // móvil (el menú nunca se espeja), como la guía OSM.
        //
        // El preview es la **última carta** de la mitad de reglas: se abre para mirar el frame, no
        // para guiar, y va justo antes del registro y las atribuciones (`PhoneUiSettingsTail`).
        val previewOn by KoveState.tftPreviewOn.collectAsState()
        val previewBmp by KoveState.tftPreview.collectAsState()
        val statusLine by KoveState.tftStatusLine.collectAsState()
        val previewKey = RemoteUiKeys.SETTINGS_TFT_PREVIEW
        Row(
            modifier = Modifier
                .remoteUiTarget(previewKey, "Preview de la TFT", { onTftPreview(!previewOn) })
                .fillMaxWidth()
                .remoteUiRing(previewKey, KoveShape.ACTION.dp)
                .clickable { onTftPreview(!previewOn) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Ver en el teléfono el frame del pintado",
                fontSize = KoveSp.BODY.sp,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Text(if (previewOn) "✓" else "", fontSize = KoveSp.BODY.sp)
        }
        Box(
            Modifier
                .fillMaxWidth(0.42f)
                .aspectRatio(TftPreview.ASPECT)
                .koveCard(),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = previewBmp
            if (bmp != null && !bmp.isRecycled) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "el frame que entra al encoder",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    "sin frame pintado",
                    fontSize = KoveSp.META.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
        Text(
            if (statusLine.isEmpty())
                "el pintado no corre" else
                statusLine,
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
}
