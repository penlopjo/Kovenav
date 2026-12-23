package es.penlopjo.kovenav.ui
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue


import android.Manifest
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.SosMessage
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.Telemetry
import es.penlopjo.kovenav.ride.SosSender
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveType
import es.penlopjo.kovenav.ui.kovePalNow
import es.penlopjo.kovenav.core.BikeInfo

/**
 * **Ajustes**, la mitad del estado del teléfono: la carta del enlace con la moto y la TFT, la
 * telemetría de la cabecera, el censo de radares y las puertas de permisos. Sale de `PhoneUi.kt`
 * (regla dura 9).
 *
 * La forma tiene **tres bloques en el orden en que el rider la lee** (`PhoneUi` los pinta uno detrás
 * de otro): el estado (`PhoneUiSettingsScreen`: enlace, moto, radares, permisos), las reglas de ruta
 * y del espejo (`PhoneUiSettingsRoutesScreen`: tipo, caminos legales, telemetría de la carta, POI de
 * la línea, transparencia, encaje, preview), y **el final** (`PhoneUiSettingsTail`: registro y
 * atribuciones). El final va al final a propósito: el log y la licencia se abren para diagnosticar,
 * no para guiar, y el `Ver todo` es un peldaño de la escalera de escapes.
 *
 * Las cartas llevan **la letra del estado** (la línea que cambia cuando el estado cambia) y **ninguna
 * letra de resumen**: la explicación de la puerta está en el código y en `docs/`, no en la carta, que
 * se lee con guantes y a 60 km/h.
 */
@Composable
internal fun PhoneUiSettingsScreen(
    form: PhoneUiForm,
    act: PhoneUiActions,
    night: Boolean,
    ble: Boolean,
    control: Boolean,
    video: Boolean,
    videoEverConnected: Boolean,
    heartbeat: Boolean,
    mirroring: Boolean,
    running: Boolean,
    ip: String,
    gateway: String,
    bytes: Long,
    frames: Long,
    tftWindow: String,
    tftDisplay: Int,
    bike: BikeInfo,
    media: String,
    call: String,
    handlebar: String,
    acc: Boolean,
    qxs: String,
    nacc: Boolean,
    permsLoc: Boolean,
    permsBgLoc: Boolean,
    permsBle: Boolean,
    permsNotif: Boolean,
    overlayGranted: Boolean,
    batteryUnrestricted: Boolean,
    census: String,
) {
    var screen by form.screen
    // Las puertas vienen en [PhoneUiActions]; los nombres se quedan como la pantalla
    // los escribió, así que el código de la pantalla es el de antes, palabra por palabra.
    val onOpenAccessibility = act.onOpenAccessibility
    val onOpenNotificationAccess = act.onOpenNotificationAccess
    val onPerms = act.onPerms
    val onRequestOverlay = act.onRequestOverlay
    val onUpdateCensus = act.onUpdateCensus
    TopBar("Ajustes", { screen = PhoneUiScreen.Main })

    // Ajustes is organised as the info panel: the same card sections the other
    // screens use, starting with the link status card. The rider opens one
    // screen and reads everything (enlace, telemetría, permisos, registro) in
    // the same shapes, so diagnosing a ride needs no new learning.
    StatusCard(
        ble = ble, control = control, video = video, heartbeat = heartbeat,
        videoEverConnected = videoEverConnected,
        mirroring = mirroring, running = running, ip = ip, gateway = gateway,
        bytes = bytes, frames = frames, tftWindow = tftWindow, tftDisplay = tftDisplay,
    )

    Section("Moto (telemetría del BLE de control)") {
        if (bike.version.isNotEmpty() || bike.odometer >= 0 || bike.tirePressure >= 0) {
            Text(
                "Moto: odómetro ${Telemetry.odoLabel(bike.odometer)} · viaje ${Telemetry.odoLabel(bike.trip)} · presión " +
                    "${bike.tirePressure} · aceite ${bike.remainingOil} · " +
                    "autonomía ${bike.endurance} · firmware ${bike.version}",
                fontSize = KoveSp.META.sp,
                fontFamily = FontFamily.Monospace,
            )
        } else {
            Text("Sin datos: el BLE de control no está conectado.", fontSize = KoveSp.BODY.sp)
        }
        if (media.isNotEmpty()) Text("Suena: $media", fontSize = KoveSp.META.sp)
        if (call.isNotEmpty()) {
            // The incoming call is the attention of the card: CartoDroid's yellow
            // (`warn`), not a red that is not in the palette.
            Text("Llamada entrante: $call", fontSize = KoveSp.META.sp, color = kovePalNow().warn)
        }
        if (handlebar.isNotEmpty()) {
            Text(
                "Manillar: $handlebar",
                fontSize = KoveSp.META.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
    }

    Section("Radares (censo OSM)") {
        // The state of the radar dataset: the count and the age of the census, the
        // line that tells the rider whether the alerts of the ride are backed by
        // today's data. It lives in **this form**, not in the panel de capas: the
        // panel is the switchboard of the map (layers, mirrors, night), and the
        // census is a local dataset that never appears painted on the map. The
        // radars the rider can act on are the ones of the corridor, and those are
        // listed in the planning card, where the same line answers that list.
        //
        // The door: the census ships in the APK and refreshes itself once a day on
        // launch (a bbox query of Overpass, ~1 min for 3.100 nodes, one request a
        // day is the polite form), so `Actualizar censo` is for wanting today's
        // answer now. It runs in background and the line above the button changes
        // when the download lands, so a press is not a wait.
        Text(census, fontSize = KoveSp.META.sp, fontFamily = FontFamily.Monospace)
        Button(
            onUpdateCensus,
            modifier = Modifier
                .remoteUiTarget(RemoteUiKeys.MAIN_CENSUS, "Actualizar censo", onUpdateCensus)
                .remoteUiRing(RemoteUiKeys.MAIN_CENSUS, KoveShape.FIELD.dp),
        ) { Text("Actualizar censo", maxLines = 1) }
    }

    // La caída y el SOS (Todo T2.2): el interruptor de la vigilancia y el aviso de que
    // **no es un dispositivo certificado**. Sólo móvil, **sin clave de anillo**: es un
    // control crítico de seguridad y no debe pulsarse desde el manillar. Apagado por
    // defecto; el estado lo escribe `toggleSosDoor` (una mesa, la lectura de aquí).
    val sosEnabled by KoveState.sosEnabled.collectAsState()
    val sosContacts by SosSender.contacts.collectAsState()
    Section("Caída y SOS") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { act.onToggleSos() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Vigilancia de caída",
                fontSize = KoveSp.BODY.sp,
                modifier = Modifier.weight(1f),
            )
            KoveStatusChip("SOS", sosEnabled)
        }
        // Contactos del SOS (como mucho 3): el selector del sistema los elige y el número
        // se lee con READ_CONTACTS. Se lists con el teléfono enmascarado (Todo T2.2).
        OutlinedButton(
            onClick = { act.onPickSosContact() },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Contactos SOS (${sosContacts.size}/${SosSender.MAX_CONTACTS})", maxLines = 1)
        }
        sosContacts.forEach { c ->
            Text(
                "· ${c.name.ifBlank { "sin nombre" }} · ${SosMessage.maskPhone(c.phone)}",
                fontSize = KoveSp.META.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
        // «Probar» (Todo T2.2): con confirmación, porque el SMS se manda de verdad
        // (con la marca «PRUEBA»). Nunca es una simulación silenciosa.
        var showTestConfirm by remember { mutableStateOf(false) }
        OutlinedButton(
            onClick = { showTestConfirm = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Probar SMS de SOS", maxLines = 1)
        }
        if (showTestConfirm) {
            AlertDialog(
                onDismissRequest = { showTestConfirm = false },
                title = { Text("¿Enviar un SMS de prueba?") },
                text = {
                    Text(
                        "Se envía de verdad, con la marca «PRUEBA» y tu ubicación, a los " +
                            "${sosContacts.size} contactos guardados. No es una caída real.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        showTestConfirm = false
                        act.onTestSos()
                    }) { Text("Enviar prueba") }
                },
                dismissButton = {
                    TextButton(onClick = { showTestConfirm = false }) { Text("Cancelar") }
                },
            )
        }
        Text(
            "Si la bici cae y no se mueve 30 s, la app avisa y, si no se cancela, envía un SMS " +
                "con la ubicación a tus contactos. No es un dispositivo certificado: confía en el " +
                "acelerómetro y el GPS del teléfono.",
            fontSize = KoveSp.META.sp,
            color = kovePalNow().soft,
        )
    }
    // **Remitente de mensajes en la TFT** (Todo T2.5): apagado por defecto. El estado lo
    // escribe `toggleMessageSenderDoor` (una mesa, la lectura de aquí). Sólo móvil, sin clave
    // de anillo: el panel nunca pinta Ajustes. En la TFT se pinta quién escribe, nunca el
    // texto del mensaje (decisión del rider D4).
    val messageSenderEnabled by KoveState.messageSenderEnabled.collectAsState()
    Section("Mensajes en la TFT") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { act.onToggleMessageSender() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Remitente en la TFT",
                fontSize = KoveSp.BODY.sp,
                modifier = Modifier.weight(1f),
            )
            KoveStatusChip("Mensajes", messageSenderEnabled)
        }
        Text(
            "Muestra quién escribe (WhatsApp, Telegram y SMS) en la TFT de la moto. " +
                "Sólo el remitente: el texto del mensaje nunca sale del teléfono.",
            fontSize = KoveSp.META.sp,
            color = kovePalNow().soft,
        )
    }
    // Los avisos de ruta (Todo T2.6): curvas peligrosas y exceso de velocidad. Cada interruptor
    // escribe su puerta (`toggleCurveAlertDoor` / `toggleSpeedAlertDoor`, una mesa, la lectura de
    // aquí). Sólo móvil, sin clave de anillo: el panel nunca pinta Ajustes. El aviso de velocidad
    // sólo existe con la guía del SDK: con caminos legales el texto lo dice.
    val curveAlertEnabled by KoveState.curveAlertEnabled.collectAsState()
    val speedAlertEnabled by KoveState.speedAlertEnabled.collectAsState()
    val legalPaths by KoveState.legalPathsOnly.collectAsState()
    Section("Avisos en ruta") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { act.onToggleCurveAlert() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Curvas peligrosas",
                fontSize = KoveSp.BODY.sp,
                modifier = Modifier.weight(1f),
            )
            KoveStatusChip("Curvas", curveAlertEnabled)
        }
        Text(
            "Avisa con voz y buecer de las curvas cerradas de la ruta, con la antelación según " +
                "la velocidad (mínimo 150 m). Un aviso por curva.",
            fontSize = KoveSp.META.sp,
            color = kovePalNow().soft,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { act.onToggleSpeedAlert() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Aviso de velocidad",
                fontSize = KoveSp.BODY.sp,
                modifier = Modifier.weight(1f),
            )
            KoveStatusChip("Velocidad", speedAlertEnabled)
        }
        Text(
            if (legalPaths) {
                "Exceso de velocidad (leve a 15%, grave a 30% por encima del límite). " +
                    "No existe con la guía por caminos legales: la ruta legal no lo da."
            } else {
                "Exceso de velocidad (leve a 15%, grave a 30% por encima del límite), " +
                    "con la guía del SDK. Un aviso por escalada."
            },
            fontSize = KoveSp.META.sp,
            color = kovePalNow().soft,
        )
    }
    Section("Permisos") {
        // La clave de cada fila es el id corto (`loc`, `ble`…), no el texto: el
        // texto cambia con el estado (`✓ …` / `… — falta`), y el anillo tiene que
        // seguir en la misma fila después de conceder el permiso. La fila completa
        // es la que el rider lee, así que `●` es la puerta del permiso (Ajustes del
        // sistema, el launcher, el recognizador: puertas de Activity, que sólo el
        // teléfono puede abrir).
        PermRow(
            "loc",
            "Ubicación (GPS para el SDK y el punto azul)",
            permsLoc,
            { onPerms(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) },
        )
        PermRow(
            "bg-loc",
            "Ubicación en segundo plano (permitir todo el tiempo, bolsillo)",
            permsBgLoc,
            {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    onPerms(listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                }
            },
        )
        PermRow(
            "ble",
            "Bluetooth (vínculo y escaneo BLE)",
            permsBle,
            { onPerms(listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)) },
        )
        PermRow(
            "notif",
            "Notificaciones y WiFi cercano (API 33+)",
            permsNotif,
            {
                onPerms(
                    listOf(
                        Manifest.permission.POST_NOTIFICATIONS,
                        Manifest.permission.NEARBY_WIFI_DEVICES,
                    ),
                )
            },
        )
        PermRow(
            "overlay",
            "Mostrar encima de otras apps (ventana del mapa en la TFT)",
            overlayGranted,
            { onRequestOverlay() },
        )
        PermRow(
            "acc",
            "Acceso de accesibilidad (música en la TFT)",
            acc,
            { onOpenAccessibility() },
        )
        // The remote is the ear of the phone: the key press only reaches the app when the
        // phone is awake (a window with focus, or the accessibility ear with the permission).
        // The field (2026-11-22, the phone in the pocket inside the hotspot) had 0 key lines
        // while the rider was pressing, so the phone says which key it heard last.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
        ) {
            KoveStatusChip("Mando QXS-001", qxs.startsWith("última"))
            Text(
                qxs,
                style = KoveType.meta,
                color = kovePalNow().ink,
                maxLines = 2,
            )
        }
        PermRow(
            "nacc",
            "Acceso a notificaciones (llamadas en la TFT)",
            nacc,
            { onOpenNotificationAccess() },
        )
        PermRow(
            "battery",
            "Batería sin restricciones (evita cortes en segundo plano)",
            batteryUnrestricted,
            { act.onRequestBattery() },
        )
        // The diagnosis the status card makes for the video, in the rider's words: the row says
        // "falta", this line says what the permission is for. Without the exemption MIUI/Doze can
        // take the foreground mirror service down with the screen off, and the mirror and the
        // handlebar die mid-ride.
        if (!batteryUnrestricted) {
            Text(
                "Con la optimización activa, Android puede suspender el espejo y el manillar con la " +
                    "pantalla apagada: exime la app para que el espejo siga vivo",
                style = KoveType.micro,
                color = kovePalNow().warn,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
            )
        }
        OutlinedButton(
            onClick = act.onOpenAppSettings,
            modifier = Modifier
                .remoteUiTarget(RemoteUiKeys.MAIN_APP_SETTINGS, "Ajustes de la app", act.onOpenAppSettings)
                .remoteUiRing(RemoteUiKeys.MAIN_APP_SETTINGS, KoveShape.FIELD.dp),
        ) { Text("Ajustes de la app (MIUI: inicio automático / ventanas)", maxLines = 1) }
    }
}

/**
 * **El final de Ajustes**: el registro y las atribuciones, después de las reglas. Son la última carta
 * de la forma porque se abren para diagnosticar la sesión, no para guiar la ruta: el rider guía con
 * las cartas de arriba y baja al log cuando algo no responde. `Ver todo` es el primer peldaño de la
 * escalera de escapes (`menuEscape` en `PhoneUi`), y la carta se queda en el mismo sitio de siempre
 * para que el anillo no se mueva al reordenar la forma.
 *
 * Las puertas `Compartir log` / `Ver todo` / `Vaciar pantalla` son de teléfono (la forma no se
 * espeja), y la letra de la carta es la del estado: el número de líneas y la ruta del fichero, no la
 * leyenda de la rotación.
 */
@Composable
internal fun PhoneUiSettingsTail(
    form: PhoneUiForm,
    act: PhoneUiActions,
    log: List<String>,
) {
    var showAll by form.showAll
    val onClearLog = act.onClearLog
    val onShareLog = act.onShareLog

    Section("Registro") {
        // Same overflow as the route card: `Compartir log` + `Ver todo` +
        // `Vaciar pantalla` eat ≈350 dp of the ≈304 dp the card leaves, so the
        // last button was measured with 0 px and wrapped one word per line
        // (a tall vertical column). Two rows with `weight(1f)`: each button
        // gets half the free width, so the words stay on one line.
        Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
            Button(
                onShareLog,
                modifier = Modifier
                    .weight(1f)
                    .remoteUiTarget(RemoteUiKeys.MAIN_SHARE_LOG, "Compartir log", onShareLog)
                    .remoteUiRing(RemoteUiKeys.MAIN_SHARE_LOG, KoveShape.FIELD.dp),
            ) {
                Text("Compartir log", maxLines = 1)
            }
            OutlinedButton(
                onClick = { showAll = !showAll },
                modifier = Modifier
                    .weight(1f)
                    .remoteUiTarget(
                        RemoteUiKeys.MAIN_LOG_EXPAND,
                        if (showAll) "Ver menos" else "Ver todo",
                        { showAll = !showAll },
                    )
                    .remoteUiRing(RemoteUiKeys.MAIN_LOG_EXPAND, KoveShape.FIELD.dp),
            ) {
                Text(if (showAll) "Ver menos" else "Ver todo", maxLines = 1)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
            OutlinedButton(
                onClearLog,
                modifier = Modifier
                    .weight(1f)
                    .remoteUiTarget(RemoteUiKeys.MAIN_LOG_CLEAR, "Vaciar pantalla", onClearLog)
                    .remoteUiRing(RemoteUiKeys.MAIN_LOG_CLEAR, KoveShape.FIELD.dp),
            ) {
                Text("Vaciar pantalla", maxLines = 1)
            }
        }
        val shown = (if (showAll) log.takeLast(200) else log.takeLast(24)).reversed()
        Text(
            "${log.size} líneas · ${shown.size} visibles · ${KoveLog.filePath()}",
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
        shown.forEach { Text(it, fontSize = KoveSp.META.sp, fontFamily = FontFamily.Monospace) }
    }

    Section("Atribuciones") {
        Text(
            "Navegación, Maps y Places bajo la licencia de Google. El protocolo de la pantalla Kove " +
                "sale del proyecto open source KoveMirror (github.com/nakturk/kovemirror).",
            fontSize = KoveSp.META.sp,
        )
        // La cadena ODbL (P6): la carta descargada es de los colaboradores de OpenStreetMap, los
        // extractos son de BBBike y el pintado es de mapsforge. La misma palabra cuelga de la
        // carta del móvil cuando el conmutador dice OSM (ui/PhoneMapOsm.kt).
        Text(
            "La cartografía OSM es © OpenStreetMap contributors (licencia ODbL); los extractos por " +
                "comunidad autónoma los genera BBBike (data.bbbike.org) y se pintan con mapsforge.",
            fontSize = KoveSp.META.sp,
        )
    }
}
