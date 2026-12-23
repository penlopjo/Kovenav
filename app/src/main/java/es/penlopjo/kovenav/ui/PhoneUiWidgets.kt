package es.penlopjo.kovenav.ui
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.wifi.WifiNetwork
import es.penlopjo.kovenav.wifi.WifiProbe
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveType
import es.penlopjo.kovenav.ui.kovePalNow

/**
 * Las primitivas del menú, compartidas por las cinco pantallas: `TopBar` con la flecha de volver,
 * `Tile` de entrada, `Section` (la carta con el título y las filas dentro), `Chip` de estado,
 * `PermRow`, `WifiRow`, `StatusCard` y la línea del siguiente paso. Salen de `PhoneUi.kt` por la
 * regla dura 9 de AGENTS.md: una primitiva de forma se escribe **una** vez, y las pantallas la
 * llaman, así que el menú y el mapa no pueden derivar en dos layouts.
 *
 * Las puertas `private` del fichero pasan a `internal` al cruzar de fichero; la clave de cada una
 * (`remoteUiTarget` / `remoteUiRing`) es la palabra que el rider ve, y viaja con el comentario que
 * la eligió.
 */
@Composable
internal fun TopBar(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
    ) {
        // The back arrow is a control of the ring, not just a touch target: with the phone in
        // the pocket, the ring has to be able to walk out of a sub-screen (`P4` in
        // `TODO-mando-ui.md`: the arrow was not in the ring, so the ring walked 5 tiles).
        // `● doble` is the same level (see the escape door above), and the rider reads the
        // arrow, so the arrow is what gets ringed.
        OutlinedButton(
            onClick = onBack,
            modifier = Modifier
                .remoteUiTarget(RemoteUiKeys.MAIN_BACK, "Volver al menú", onBack)
                .remoteUiRing(RemoteUiKeys.MAIN_BACK, KoveShape.FIELD.dp),
        ) { Text("← Main") }
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
    HorizontalDivider()
}

@Composable
internal fun Tile(title: String, sub: String, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier
            .remoteUiTarget(title, title, onClick)
            .fillMaxWidth()
            .remoteUiRing(title, KoveShape.ACTION.dp),
    ) {
        Column(modifier = Modifier.padding(KoveSpace.PAD.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = KoveSp.SECTION.sp)
            Text(sub, fontSize = KoveSp.BODY.sp)
        }
    }
}

/**
 * One card section, the same shape in every screen: title on top, rows inside. The
 * Ajustes panel, the track lists, the WiFi rows and the permissions all use it, so the
 * rider reads the same layout everywhere. The card is the shared card surface (the same
 * radius, lift and hairline as the cards of the map), so the menu and the map are one family.
 */
@Composable
internal fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    KoveSectionCard(title, modifier = Modifier.fillMaxWidth()) {
        content()
    }
}

@Composable
internal fun WifiRow(
    n: WifiNetwork,
    savedSsid: String,
    onUseNetwork: (String) -> Unit,
    onJoinNetwork: (String) -> Unit,
) {
    // La regla de la fila es la misma regla de `WifiProbe.connectStepOf`: una red **guardada**
    // no se vuelve a elegir, se conecta; y la label del botón es la palabra que el rider ve y la
    // que el anillo nombra, así que `Conectar` (guardada) y `Unirse` (hay que escribir la
    // contraseña) son puertas distintas y la fila no miente.
    val saved = n.ssid == savedSsid
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = KoveSpace.XS.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                (if (n.bikeHotspot) "★ " else "") + n.ssid +
                    (if (n.bikeHotspot) "  (moto)" else "") +
                    (if (n.connected) "  · conectado" else "") +
                    (if (saved && !n.connected) "  · guardada" else ""),
                style = KoveType.cardTitle,
            )
            val detail = buildString {
                append(n.security)
                if (n.band.isNotEmpty()) append(" · ${n.band}")
                if (n.rssi != 0) append(" · ${n.rssi} dBm (${n.signal})")
                if (saved) append(" · guardada en el móvil")
                if (n.connected) append(" · IP ${n.phoneIp} · gw ${n.gateway}")
            }
            Text(detail, style = KoveType.mono, color = kovePalNow().soft)
        }
        if (n.connected) {
            val key = RemoteUiKeys.wifiUsar(n.ssid)
            OutlinedButton(
                onClick = { onUseNetwork(n.ssid) },
                modifier = Modifier
                    .remoteUiTarget(key, "Usar ${n.ssid}", { onUseNetwork(n.ssid) })
                    .remoteUiRing(key, KoveShape.FIELD.dp),
            ) { Text("Usar") }
        } else {
            val key = RemoteUiKeys.wifiJoin(n.ssid)
            val label = if (saved) "Conectar" else "Unirse"
            OutlinedButton(
                onClick = { onJoinNetwork(n.ssid) },
                modifier = Modifier
                    .remoteUiTarget(key, "$label ${n.ssid}", { onJoinNetwork(n.ssid) })
                    .remoteUiRing(key, KoveShape.FIELD.dp),
            ) { Text(label, maxLines = 1) }
        }
    }
}

@Composable
internal fun StatusCard(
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
) {
    // Ajustes opens with this card, so the panel and the settings read the same.
    Section("Enlace con la moto · TFT y TCP") {
        // The five link chips must never share one line: a plain Row gives each
        // chip the width that is left, and the last one «Mirror» was squeezed to
        // five dp, so its letters went down the screen one by one. FlowRow puts
        // three on the first line and the rest below, each chip with the width it
        // needs, and `maxLines = 1` makes any overflow an ellipsis, not a column.
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
            maxItemsInEachRow = 3,
        ) {
            Chip("BLE", ble)
            Chip("Control", control)
            Chip("Vídeo", video)
            Chip("HB", heartbeat)
            Chip("Mirror", mirroring)
            Chip("Servicio", running)
        }
        Text(
            "IP ${ip} · gateway ${gateway} · ${bytes / 1024} KB · frames ${frames}",
            style = KoveType.body,
        )
        Text(
            "Pantalla TFT: display $tftDisplay · $tftWindow",
            style = KoveType.bodyBold,
        )
        // Field diagnosis: the rider reads the missing step in words, no PC needed.
        if (running && !video) {
            Text(
                if (videoEverConnected)
                    "Se cayó el vídeo de la TFT: la pantalla se queda sin imagen. La TFT " +
                        "vuelve a llamar sola; si no vuelve, revisa el hotspot de la moto."
                else
                    "La moto no abre el puerto de vídeo (15456): el teléfono tiene que estar " +
                        "en el hotspot CQKY_… de la moto; la TFT arranca la pantalla al " +
                        "recibir la orden de mirroring.",
                style = KoveType.meta,
                color = kovePalNow().accent,
            )
        }
        if (running && tftWindow == "sin ventana") {
            Text(
                "La TFT usa el pintado propio. Con el móvil encendido, la ventana propia necesita " +
                    "el permiso «Mostrar sobre otras apps»; el espejo del móvil es una opción separada.",
                style = KoveType.meta,
                color = kovePalNow().accent,
            )
        }
    }
}

/**
 * One permission row: the state word and its grant door. The row carries the ring, keyed on
 * the short id (not on the label, which changes with `✓` / `— falta`), so the ring stays on the
 * permission after it is granted, and `●` opens the door of the permission (Ajustes, el launcher
 * de overlays, el recognizador: puertas de Activity, que sólo el teléfono puede abrir). The word
 * is `accent` when the permission is there and `warn` when it is missing: the same semantics as
 * the status card chips (a link that is not there is yellow, never cyan), so a missing permission
 * reads yellow from a distance, in the sun.
 */
@Composable
internal fun PermRow(id: String, label: String, ok: Boolean, action: () -> Unit) {
    val key = RemoteUiKeys.perm(id)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (ok) "✓ $label" else "$label — falta",
            style = KoveType.body,
            modifier = Modifier.weight(1f),
            color = if (ok) kovePalNow().accent else kovePalNow().warn,
        )
        OutlinedButton(
            onClick = action,
            modifier = Modifier
                .remoteUiTarget(key, (if (ok) "Revisar " else "Conceder ") + label, action)
                .remoteUiRing(key, KoveShape.FIELD.dp),
        ) { Text(if (ok) "Revisar" else "Conceder", maxLines = 1) }
    }
}

/**
 * The link chips of the status card: the state is the colour of the chip and its outline, so
 * `BLE ✓` is the cyan chip (`accent`) of a live link and `Vídeo —` is the yellow chip (`warn`) of
 * a link that is not there. The chip is the shared stadium of the app (see [KoveStatusChip]), so
 * the menu and the map read the same sign.
 */
@Composable
internal fun Chip(label: String, on: Boolean) {
    KoveStatusChip(label, on)
}
internal fun tbtLine(distanceToStepMeters: Int, road: String, remainingMeters: Int, remainingSeconds: Int): String =
    if (distanceToStepMeters >= 0) {
        "→ ${road.ifEmpty { "?" }} en $distanceToStepMeters m · " +
            "total ${(remainingMeters / 1000f)} km · ${(remainingSeconds / 60)} min"
    } else {
        "Esperando datos de pasos del SDK…"
    }

/** epoch ms → `HH:mm` local: la hora de paso del tiempo en ruta (T1.4) se pinta con el reloj
 *  del rider. Lo comparten la sección de gestión de tracks y la línea de aviso de la carta. */
internal fun hhmm(ms: Long): String =
    java.time.Instant.ofEpochMilli(ms)
        .atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
