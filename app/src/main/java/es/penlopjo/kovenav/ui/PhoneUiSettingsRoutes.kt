package es.penlopjo.kovenav.ui
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue


import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.Telemetry
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.MapTopBand
import es.penlopjo.kovenav.core.MapBottomBand
import es.penlopjo.kovenav.core.MirrorFrame
import es.penlopjo.kovenav.core.MirrorPathGate
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.TftPreview
import es.penlopjo.kovenav.core.RouteType
import es.penlopjo.kovenav.mirror.MirrorService
import es.penlopjo.kovenav.ui.theme.KovePanelAlpha
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveScroll
import es.penlopjo.kovenav.ui.kovePalNow

/**
 * **Ajustes**, la mitad de las reglas de ruta: `Tipo de ruta`, la carta de telemetría (`Bat` `Aut`
 * `Comb`), el tick de POI de la línea de la izquierda, la familia **Rutas solo por caminos
 * legales**, el preview del frame pintado y la transparencia de las cartas. Sale de `PhoneUi.kt`
 * (regla dura 9).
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
    val onMirrorPad = act.onMirrorPad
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
        Text(
            if (typesEnabled) "tocar una opción la pone, y la ruta se calcula con ella"
            else "opciones desactivadas: ${RouteFamily.reasonDisabled(legalPaths)}",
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
        Text(
            Telemetry.stateLine(flags),
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            "la batería la da Android sin permiso; autonomía y litros no tienen fuente en la cabecera " +
                "hoy: la fila pinta sin dato hasta A35",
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
        Text(
            "la línea pinta lo que queda por delante, a ≤ ${RouteLine.cutMeters()} m de la carretera " +
                "(lo que se ve desde el manillar, banda 100-200 m, a medir en campo, A32): tope " +
                "${RouteLine.MAX_MARKS} en el móvil, ${RouteLine.MAX_PANEL_MARKS} en la TFT (no hay scroll). " +
                "El corredor admite paradas a ≤ 1000 m: la lista de paradas y el raíl no son el mismo filtro",
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            "paradas ● y destino 🏁 se pintan siempre; 📷 sólo si la fila está on, y sólo cámaras que miran",
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            "Radar no se busca en Places: lo contesta el censo de RadarStore en la misma carretera. " +
                "El aviso de 1 Hz sigue en 📷 de las capas",
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
    }

    Section("Rutas solo por caminos legales") {
        // La familia de rutas es la regla del rider: la carretera de carriles va a Google
        // Maps, la carretera con caminos va al router. El interruptor es una sola fila, y
        // la leyenda de la tabla de vías (`RouteFamily`) se escribe aquí, con la legalidad
        // de cada vía para una moto, porque el tipo de vía es la puerta y el rider lleva la
        // ley. La forma Ajustes no se espeja, así que la clave es de teléfono
        // (`ring-keys.ps1` la lista como hueco de teléfono): el rider de la bici guía con la
        // fila que el teléfono dejó, y la carta pintada lee la misma fila.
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
            "set de siempre: autopista, autovía, nacional, comarcal, local, calle, " +
                "servidumbre, camino público, track legal, ciclocalle, calzada compartida",
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            "set de caminos (solo con la fila on): sendero, zona peatonal, senda, escaleras, " +
                "camino de caballería, camino privado",
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            "NO legales para moto: senda, escaleras, zona peatonal, camino de caballería, camino privado",
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            "router: $osmHost",
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
    Section("Encaje del espejo en la TFT") {
        // **Cómo se encaja la pantalla del teléfono en la TFT** (A36, la lectura del rider del 2026-11-28).
        // El **camino** (pintado / espejo) **no** es una fila de Ajustes: el rider entra en cada camino por la
        // puerta que ya tiene, `Iniciar mirroring` con la pantalla encendida espeja el teléfono, y el pintado
        // entra cuando la pantalla duerne. Dos filas `Pintado` / `Espejo` eran dos selectores de algo que el
        // rider no elige, y el campo lo dijo: `la proyección la hace bien` sin tocarlos. Lo que sí es del rider
        // es **el encaje**: la mesa `MirrorFrame` da la display con el aspect del teléfono medido, la franja
        // recortada por las **bandas medidas** y el pad en mm de la pantalla del teléfono. La mesa la consume el
        // productor de textura del espejo, y la forma Ajustes **no** se espeja, así que las claves son de
        // teléfono (`ring-keys.ps1` no escanea este fichero).
        //
        // Las filas van en `RemoteUiLazyColumn`: la forma Ajustes es un `Column` con `verticalScroll`, y un
        // `Column` compone filas fuera del pliegue que entrarían en el anillo sin estar dibujadas.
        val mode by KoveState.mirrorMode.collectAsState()
        val padTop by KoveState.mirrorPadTopMm.collectAsState()
        val padBottom by KoveState.mirrorPadBottomMm.collectAsState()
        val topBand by MapTopBand.bandPx.collectAsState()
        val bottomBand by MapBottomBand.topPx.collectAsState()
        // La medida del teléfono, no un número inventado (norma dura 4): el ancho y el alto reales del
        // dispositivo dan el aspect, y la display virtual se crea con ese aspect, como hace kovemirror.
        val dm = LocalContext.current.resources.displayMetrics
        val phoneW = dm.widthPixels
        val phoneH = dm.heightPixels
        // La display del aspect del teléfono, la que crea el productor: la escala al display es `dh/phoneH`, y
        // la carta dice los px de la display que el pad añade, no sólo los mm que el rider pidió.
        val dh = MirrorFrame.displayOf(phoneW, phoneH).second
        // El modo de encajar la pantalla del teléfono en la TFT. La mesa es `MirrorFrame`: la display hace el
        // aspect del teléfono, y la franja recortada por las **bandas medidas** llena la panel. `estira` es lo que
        // el campo midió estirado (la display de aspect de panel de kovemirror).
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
        // Los dos pads de recorte, en **mm de la pantalla del teléfono**: el corte es la banda medida **más** el
        // pad pedido, y la franja se detiene en el suelo de la letra. Con `max` el pad era invisible: la tanda de
        // la tarde del 2026-11-28 midió la banda de arriba en 161 px de display y la de abajo en 226, y los pads
        // que arrastró el rider (0..13 mm = 0..128 px) quedaron por debajo, así que el viewport no se movió y el
        // rider leyó `siguen cortando la pantalla en el mismo sitio`. La fila dice los px de la display que el
        // pad añade, y la línea de estado dice el corte entero, para poder comprobarlo desde el log.
        // El mando no arrastra, así que `●` es la puerta de **un paso** (1 mm, y al techo vuelve a 0), la misma
        // regla del slider de transparencia.
        val cut = MirrorFrame.cropOf(
            mode, phoneW, phoneH, dm.densityDpi, MirrorService.TFT_DPI, topBand, bottomBand, padTop, padBottom
        )
        // **Los pads sólo cortan en `recorta`**, y la carta lo dice con la palabra de la mesa: la tanda entera de
        // la tarde se hizo en `estira` (752 líneas `encaje estira` en el log), y en la pantalla entera un pad no
        // puede recortar nada. El rider que arrastra en `estira` ve una fila que no hace nada, y la fila tiene
        // que decir por qué.
        Text(MirrorFrame.padHint(mode), fontSize = KoveSp.META.sp, fontFamily = FontFamily.Monospace)
        listOf(true, false).forEach { top ->
            val pad = if (top) padTop else padBottom
            val padKey = if (top) RemoteUiKeys.SETTINGS_MIRROR_PAD_TOP else RemoteUiKeys.SETTINGS_MIRROR_PAD_BOTTOM
            val padDisplayPx = MirrorFrame.phonePxToDisplayPx(
                MirrorFrame.mmToPhonePx(pad, dm.densityDpi), phoneH, dh
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Pad de recorte ${if (top) "arriba" else "abajo"}",
                    fontSize = KoveSp.BODY.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "$pad mm · +$padDisplayPx px de display",
                    fontSize = KoveSp.BODY.sp,
                    color = kovePalNow().accent,
                )
            }
            Slider(
                value = pad,
                onValueChange = { onMirrorPad(top, it) },
                valueRange = MirrorFrame.PAD_MIN_MM..MirrorFrame.PAD_MAX_MM,
                steps = (MirrorFrame.PAD_MAX_MM / MirrorFrame.PAD_STEP_MM).toInt() - 1,
                modifier = Modifier
                    .remoteUiTarget(
                        padKey,
                        "Pad ${if (top) "arriba" else "abajo"} $pad mm",
                        { onMirrorPad(top, MirrorFrame.stepUpMm(pad)) },
                    )
                    .remoteUiRing(padKey, KoveShape.FIELD.dp),
            )
        }
        // **La línea de estado está en la carta**, no comentada: es la cadena que lee el log de campo, y sin ella
        // el rider arrastra los dos sliders sin ver ni el modo, ni las bandas, ni el corte que la mesa saca.
        Text(
            MirrorFrame.stateLine(mode, phoneW, phoneH, dm.densityDpi, MirrorService.TFT_DPI, cut, padTop, padBottom),
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            "la banda medida de arriba es ${topBand} px y la de abajo ${bottomBand} px, en px de la raíz " +
                "del teléfono (el panel de capas, la píldora, la carta de giros del SDK, la carta de ruta y el " +
                "footer del SDK)",
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
    Section("Preview de la TFT") {
        // El bolsillo no puede ver el frame que entra al encoder: con el móvil encendido la Kove
        // espeja la pantalla del teléfono, así que la pantalla del teléfono **ya es** el preview
        // de esa vía, y con el móvil apagado el pintado compone el frame en la sombra. El box
        // pinta la **misma** fuente del encoder (el bitmap de `TftFrameSource.compose`), copiada
        // a media resolución y cada 10 frames, nunca un segundo dibujado, y la línea de estado es
        // la cadena que lee el log de campo, no un texto inventado. La fila es puerta sólo del
        // móvil (el menú nunca se espeja), como la guía OSM.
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
                "el pintado no corre: con el móvil encendido la TFT espeja la pantalla del teléfono" else
                statusLine,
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
        Text(
            "0 % es la carta opaca; 80 % deja la carretera casi entera detrás de las cartas",
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            "la carta de CartoDroid está en 56 % de día y 20 % de noche",
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
}
