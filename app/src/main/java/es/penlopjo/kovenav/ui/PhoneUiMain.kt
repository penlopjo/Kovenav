package es.penlopjo.kovenav.ui
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue


import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.wifi.WifiNetwork
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.core.TbtInfo

/**
 * La pantalla **Main** del menú (ver el KDoc de [PhoneUi]): la raíz con la única puerta de conectar
 * la moto, los seis tiles del día y la tira del siguiente paso. Sale de `PhoneUi.kt` por la regla
 * dura 9 de AGENTS.md (una pantalla del rider = un fichero): las puertas, las claves del anillo y
 * los comentarios que eligieron la clave viajan con el código, así que la pantalla no cambió, sólo
 * el fichero que la escribe.
 */
@Composable
internal fun PhoneUiMainScreen(
    form: PhoneUiForm,
    act: PhoneUiActions,
    running: Boolean,
    wifiOn: Boolean,
    savedWifi: String,
    wifiNetworks: List<WifiNetwork>,
    joinedBike: WifiNetwork?,
    connectMac: String,
    connectSsid: String,
    route: List<Prediction>,
    navRunning: Boolean,
    navStatus: String,
    tbt: TbtInfo,
) {
    var screen by form.screen
    var mac by form.mac
    var ssid by form.ssid
    // Las puertas vienen en [PhoneUiActions]; los nombres se quedan como la pantalla
    // los escribió, así que el código de la pantalla es el de antes, palabra por palabra.
    val onConnectBike = act.onConnectBike
    val onShowMap = act.onShowMap
    val onStopMirror = act.onStopMirror
    val onUseBondedMac = act.onUseBondedMac
    val onUseNetwork = act.onUseNetwork
    Text("KoveNav · Kove 800X", style = MaterialTheme.typography.titleLarge)

    // The link status card is not here: it opens Ajustes, which is organised
    // as the info panel. Main keeps only what the rider presses with the
    // gloves on, plus the next-turn strip.

    // Connect / disconnect the bike: one press, in the honest order.
    // The phone has to be inside the bike hotspot for the TFT to reach
    // it, so the button first gets the rider into `CQKY_…` (Android only
    // joins with a system dialog) and only mirrors once it is in.
    Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
        // El anillo llega hasta estos dos botones (P4 de `TODO-mando-ui.md`: eran la
        // raíz del menú sin anillo, y el rider con guantes no podía conectar la moto
        // desde la raíz). Se registran **sólo cuando están habilitados**, y la label
        // es la palabra que el rider ve, así que el log nombra la puerta que abre.
        val connectAction: () -> Unit = {
            // Persist the pair actually used, so the next press and
            // the auto-mirroring start from the same values.
            if (connectMac.isNotEmpty() && connectMac != mac) {
                mac = connectMac
                onUseBondedMac(connectMac)
            }
            if (connectSsid.isNotEmpty() && connectSsid != ssid) {
                ssid = connectSsid
                onUseNetwork(connectSsid)
            }
            onConnectBike(connectMac, connectSsid)
        }
        val canConnect = !running && (joinedBike != null || connectSsid.isNotEmpty())
        val connectLabel = when {
            running -> "Conectado"
            joinedBike == null && connectSsid == savedWifi -> "Conectar WiFi guardado"
            joinedBike == null -> "Conectar WiFi de la moto"
            else -> "Conectar moto"
        }
        Button(
            onClick = connectAction,
            enabled = canConnect,
            modifier = Modifier
                .weight(1f)
                .then(
                    if (canConnect) {
                        Modifier
                            .remoteUiTarget(RemoteUiKeys.MAIN_CONNECT, connectLabel, connectAction)
                            .remoteUiRing(RemoteUiKeys.MAIN_CONNECT, KoveShape.FIELD.dp)
                    } else Modifier,
                ),
        ) {
            Text(connectLabel, maxLines = 1)
        }
        // `Desconectar` de la raíz es la misma puerta que `Parar` de la ventana TFT
        // en Conexión (escribe la misma bandera de mirroring), así que la misma clave.
        OutlinedButton(
            onClick = onStopMirror,
            enabled = running,
            modifier = Modifier
                .weight(1f)
                .then(
                    if (running) {
                        Modifier
                            .remoteUiTarget(RemoteUiKeys.MAIN_MIRROR_STOP, "Desconectar moto", onStopMirror)
                            .remoteUiRing(RemoteUiKeys.MAIN_MIRROR_STOP, KoveShape.FIELD.dp)
                    } else Modifier,
                ),
        ) { Text("Desconectar", maxLines = 1) }
    }
    // The pair used is shown, so a press that does nothing is diagnosable
    // without opening the log: which half is missing and how to fix it.
    Text(
        when {
            !wifiOn ->
                "El WiFi del teléfono está apagado: enciéndelo y vuelve a pulsar"
            connectMac.isEmpty() && connectSsid.isEmpty() ->
                "Falta el BLE (registra la moto y pulsa «Detectar moto BLE») " +
                    "y el hotspot (únete al CQKY_… en Ajustes WiFi)"
            connectMac.isEmpty() ->
                "Falta el MAC BLE: registra la moto y pulsa «Detectar moto BLE»"
            joinedBike == null && connectSsid == savedWifi ->
                "Estás fuera del hotspot $connectSsid, pero está guardada en el teléfono: " +
                    "la app selecciona esa red, la pide sin preguntar y suelta la red actual; " +
                    "el mirroring arranca al entrar, con esta misma pulsación."
            joinedBike == null ->
                "No estás unido al hotspot $connectSsid: la app manda la sugerencia " +
                    "y abre Ajustes WiFi (es la primera vez: hay que escribir la " +
                    "contraseña). Estando dentro, vuelve a pulsar y arranca el mirroring."
            else -> "Conectar usa BLE ${connectMac.uppercase()} · WiFi $connectSsid"
        },
        fontSize = KoveSp.META.sp,
        fontFamily = FontFamily.Monospace,
    )

    Tile("Mapa", "Tu posición y el track trazado, en la pantalla", onShowMap)
    Tile("Buscar destino", "Escribe o dicta el lugar; se añade al track", { screen = PhoneUiScreen.Search })
    Tile(
        "Gestión de tracks",
        if (route.isEmpty()) "Vacío: añade lugares en la búsqueda"
        else "${route.size} waypoints · navegar · GPX",
        { screen = PhoneUiScreen.Tracks },
    )
    Tile("Conexión con la moto", "WiFi hotspot · BLE · mirroring · modo noche", { screen = PhoneUiScreen.Connection })
    Tile("Ajustes", "Enlace, telemetría, permisos, acceso y registro", { screen = PhoneUiScreen.Settings })

    // Next-turn strip: the rider glances at the phone, not the log.
    if (navRunning) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
        ) {
            // The SDK's own Google Maps arrow (BITMAP step images).
            tbt.maneuverIcon?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = "Maniobra",
                    modifier = Modifier.size(KoveSize.MANEUVER_ICON.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Navegando · $navStatus", fontWeight = FontWeight.Bold, fontSize = KoveSp.BODY.sp)
                Text(tbtLine(tbt.distanceToStepMeters, tbt.road, tbt.remainingMeters, tbt.remainingSeconds))
            }
        }
    }
}
