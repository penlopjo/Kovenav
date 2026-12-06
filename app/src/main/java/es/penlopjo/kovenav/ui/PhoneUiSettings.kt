package es.penlopjo.kovenav.ui
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue


import android.Manifest
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RemoteUiKeys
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
    androidAuto: Boolean,
    androidAutoStandalone: Boolean,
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
        mirroring = mirroring, running = running, ip = ip, gateway = gateway,
        bytes = bytes, frames = frames, tftWindow = tftWindow, tftDisplay = tftDisplay,
    )

    Section("Moto (telemetría del BLE de control)") {
        if (bike.version.isNotEmpty() || bike.odometer >= 0 || bike.tirePressure >= 0) {
            Text(
                "Moto: odómetro ${bike.odometer} · viaje ${bike.trip} · presión " +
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

    Section("Android Auto") {
        // The secondary screen is not the full Android Auto interface and has no handlebar input.
        // El botón va en su propia línea: con chip + texto largo + botón en una sola fila el
        // botón queda comprimido a un sliver inapto para tocar (se ve en el XML de la pantalla).
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
        ) {
            KoveStatusChip("Android Auto", androidAuto)
            Text(
                if (androidAuto) "on — segunda pantalla de Open Headunit; sin prueba en moto"
                else "off",
                style = KoveType.meta,
                color = if (androidAuto) kovePalNow().warn else kovePalNow().soft,
                maxLines = 3,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            "En Open Headunit activa Segunda pantalla → Transmisión de red (puerto 5000) y una ruta " +
                "en Google Maps. Muestra mapa o indicaciones, no Android Auto completo ni mando. " +
                "La transmisión puede ser visible para otros dispositivos de la red.",
            style = KoveType.meta,
        )
        OutlinedButton(
            onClick = { act.onAndroidAuto(!androidAuto) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (androidAuto) "Apagar" else "Encender", maxLines = 1)
        }
        // **La opción autónoma**: la sesión propia de KoveNav al servidor de unidad principal
        // (5277), en vez de la segunda pantalla de Open Headunit. Experimental y sin prueba en
        // moto: el texto dice eso y no afirma imagen, mando ni audio.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
        ) {
            KoveStatusChip("Autónomo", androidAutoStandalone)
            Text(
                if (androidAutoStandalone) "on — sesión propia al servidor de unidad principal (5277); experimental; sin prueba en moto"
                else "off",
                style = KoveType.meta,
                color = if (androidAutoStandalone) kovePalNow().warn else kovePalNow().soft,
                maxLines = 3,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            "Inicia el servidor de unidad principal en Android Auto (⋮ › Start head unit server) y " +
                "selecciona antes una credencial autorizada. Sin autenticar el servidor; sin mando ni " +
                "audio todavía. Las dos opciones de Android Auto no pueden estar encendidas a la vez.",
            style = KoveType.meta,
        )
        OutlinedButton(
            onClick = { act.onAndroidAutoStandalone(!androidAutoStandalone) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (androidAutoStandalone) "Apagar autónomo" else "Encender autónomo", maxLines = 1)
        }
        Text(
            "Receptor propio en desarrollo: instala una credencial autorizada y selecciona su " +
                "certificado; la opción autónoma de arriba la usa para diala al servidor de unidad " +
                "principal. La sesión autónoma sigue experimental: sin prueba física en moto.",
            style = KoveType.meta,
        )
        OutlinedButton(onClick = act.onInstallAutoIdentity, modifier = Modifier.fillMaxWidth()) {
            Text("Instalar credencial", maxLines = 1)
        }
        OutlinedButton(onClick = act.onSelectAutoIdentity, modifier = Modifier.fillMaxWidth()) {
            Text("Seleccionar credencial", maxLines = 1)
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
    }
}
