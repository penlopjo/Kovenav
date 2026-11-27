package es.penlopjo.kovenav.ui
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue


import android.Manifest
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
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
 * telemetría de la cabecera, el censo de radares, las puertas de permisos y las herramientas del
 * log. Sale de `PhoneUi.kt` (regla dura 9); las reglas de **ruta** (tipo, telemetría de la carta,
 * POI de la línea, familia de caminos, preview, transparencia) viven en `PhoneUiSettingsRoutes.kt`,
 * y `PhoneUi` pinta las dos mitades de la misma forma, en el mismo orden que el rider las lee.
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
    permsBle: Boolean,
    permsNotif: Boolean,
    overlayGranted: Boolean,
    census: String,
    log: List<String>,
) {
    var screen by form.screen
    var showAll by form.showAll
    // Las puertas vienen en [PhoneUiActions]; los nombres se quedan como la pantalla
    // los escribió, así que el código de la pantalla es el de antes, palabra por palabra.
    val onClearLog = act.onClearLog
    val onOpenAccessibility = act.onOpenAccessibility
    val onOpenNotificationAccess = act.onOpenNotificationAccess
    val onPerms = act.onPerms
    val onRequestOverlay = act.onRequestOverlay
    val onShareLog = act.onShareLog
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
    }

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
        Text(
            "Fichero en el teléfono: ${KoveLog.filePath()}\n" +
                "(rota a kovenav-fecha.log al llegar a 2 MB, se guardan 12 sesiones)",
            fontSize = KoveSp.META.sp,
            fontFamily = FontFamily.Monospace,
        )
        val shown = (if (showAll) log.takeLast(200) else log.takeLast(24)).reversed()
        Text(
            "${log.size} líneas en memoria · de más nueva a más vieja (${shown.size} visibles)",
            fontSize = KoveSp.META.sp,
        )
        shown.forEach { Text(it, fontSize = KoveSp.META.sp, fontFamily = FontFamily.Monospace) }
    }

    Section("Atribuciones") {
        Text(
            "Atribuciones: los componentes de Google Navigation SDK, Maps SDK y " +
                "Places API incluidos en la app están bajo la licencia de Google " +
                "(ver NOTICE.txt del SDK). El protocolo de la pantalla Kove se " +
                "implementó a partir del proyecto open source KoveMirror " +
                "(github.com/nakturk/kovemirror).",
            fontSize = KoveSp.META.sp,
        )
    }
}
