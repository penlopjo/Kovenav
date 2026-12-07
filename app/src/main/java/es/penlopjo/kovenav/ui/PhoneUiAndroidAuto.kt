package es.penlopjo.kovenav.ui
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MirrorFrame
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveType

/**
 * **Android Auto**, la carta propia que el rider pidió el 2026-12-07 («no tiene mucho sentido
 * tenerlo en ajustes»). Sale de `PhoneUiSettings.kt` **palabra por palabra** (regla dura 9:
 * partir es mover): las dos opciones, sus textos, sus botones y sus comentarios son los de antes;
 * sólo cambian de carta y se agrupan en secciones que el rider lee de arriba abajo: la
 * segunda pantalla de Open Headunit, la sesión autónoma, la credencial del receptor propio y
 * el encaje en la TFT (márgenes + estirar en horizontal).
 *
 * Las puertas viven en [PhoneUiActions] (`onAndroidAuto`, `onAndroidAutoStandalone`,
 * `onInstallAutoIdentity`, `onSelectAutoIdentity`, `onAndroidAutoMargins`, `onAndroidAutoStretch`)
 * y el anillo nunca ve esta pantalla: igual que Ajustes, no se espeja.
 */
@Composable
internal fun PhoneUiAndroidAutoScreen(
    form: PhoneUiForm,
    act: PhoneUiActions,
    androidAuto: Boolean,
    androidAutoStandalone: Boolean,
) {
    var screen by form.screen
    TopBar("Android Auto", { screen = PhoneUiScreen.Main })

    Section("Segunda pantalla (Open Headunit)") {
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
    }

    Section("Sesión autónoma (unidad principal)") {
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
    }

    Section("Credencial del receptor") {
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

    Section("Encaje en la TFT") {
        // La moto pinta encima de la TFT su propia cabecera y pie (velocidad, rpm). Estos
        // controles reservan espacio para esas bandas y deciden cómo encaja el vídeo de
        // Android Auto: «Estirar en horizontal» lo estira a lo ancho de la franja (desaparecen
        // las franjas laterales) o lo encaja proporcional; los sliders afinan la franja.
        // Márgenes y estirado propios de AA: el mirroring del teléfono tiene los suyos.
        val stretch by KoveState.androidAutoStretch.collectAsState()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Estirar en horizontal", fontSize = KoveSp.BODY.sp, modifier = Modifier.weight(1f))
            Switch(
                checked = stretch,
                onCheckedChange = act.onAndroidAutoStretch,
                modifier = Modifier
                    .remoteUiTarget(
                        RemoteUiKeys.ANDROID_AUTO_STRETCH,
                        "Estirar en horizontal",
                        { act.onAndroidAutoStretch(!stretch) },
                    )
                    .remoteUiRing(RemoteUiKeys.ANDROID_AUTO_STRETCH, KoveShape.FIELD.dp),
            )
        }
        AndroidAutoMarginControls { act.onAndroidAutoMargins(it) }
    }
}

@Composable
private fun AndroidAutoMarginControls(onChange: (MirrorFrame.Margins) -> Unit) {
    val margins by KoveState.androidAutoMargins.collectAsState()
    MirrorMarginSlider("Cabecera", RemoteUiKeys.ANDROID_AUTO_MARGIN_TOP, margins.top) {
        onChange(margins.copy(top = it))
    }
    MirrorMarginSlider("Pie", RemoteUiKeys.ANDROID_AUTO_MARGIN_BOTTOM, margins.bottom) {
        onChange(margins.copy(bottom = it))
    }
    Text(
        "Espacio reservado en la TFT para las bandas de la moto (velocidad, rpm). Reducirlo " +
            "amplía el vídeo de Android Auto, pero puede ocultar su barra inferior. Sólo afecta " +
            "a Android Auto; el mirroring del teléfono tiene los suyos en Ajustes.",
        fontSize = KoveSp.META.sp,
        fontFamily = FontFamily.Monospace,
    )
}