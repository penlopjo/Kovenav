package es.penlopjo.kovenav.ui
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveType

/**
 * **Android Auto**, la carta propia que el rider pidió el 2026-12-07 («no tiene mucho sentido
 * tenerlo en ajustes»). Se lee de arriba abajo: la sesión autónoma (la senda completa, con
 * mando y audio), la credencial del receptor propio y el encaje en la TFT (márgenes + estirar
 * en horizontal).
 *
 * La **segunda pantalla de Open Headunit** (puerto 5000) se quitó de la carta el 2026-12-08:
 * sólo se usó en pruebas y no es la senda del producto. Su código (puerta `androidAuto`,
 * `AndroidAutoLink`, la rama de `androidAutoGate`) queda inalcanzable a la espera de purgarlo
 * entero; la decisión y su razón viven en `docs/android-auto.md`.
 *
 * Las puertas viven en [PhoneUiActions] (`onAndroidAutoStandalone`, `onInstallAutoIdentity`,
 * `onSelectAutoIdentity`, `onAndroidAutoMargins`, `onAndroidAutoStretch`) y el anillo nunca ve
 * esta pantalla: igual que Ajustes, no se espeja.
 */
@Composable
internal fun PhoneUiAndroidAutoScreen(
    form: PhoneUiForm,
    act: PhoneUiActions,
    androidAutoStandalone: Boolean,
) {
    var screen by form.screen
    TopBar("Android Auto", { screen = PhoneUiScreen.Main })

    Section("Android Auto (sesión propia)") {
        // **La opción Android Auto (sesión propia)**: la sesión propia de KoveNav al servidor de
        // unidad principal (5277), en vez de la segunda pantalla de Open Headunit. Off por
        // defecto en cada arranque: sólo este botón la activa (decisión del rider 2026-12-10).
        // Experimental y sin prueba en moto: el texto dice eso y no afirma imagen, mando ni audio.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
        ) {
            KoveStatusChip("Android Auto", androidAutoStandalone)
            Text(
                if (androidAutoStandalone) "on — sesión propia al servidor de unidad principal (5277); el camino se fija a pintado"
                else "off — la TFT pinta el mapa; se activa con «Iniciar Android Auto»",
                style = KoveType.meta,
                color = if (androidAutoStandalone) kovePalNow().warn else kovePalNow().soft,
                maxLines = 3,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            "Inicia el servidor de unidad principal en Android Auto (⋮ › Start head unit server) y " +
                "selecciona una credencial autorizada. Experimental: sin autenticar el servidor, " +
                "sin mando ni audio todavía.",
            style = KoveType.meta,
        )
        OutlinedButton(
            onClick = { act.onAndroidAutoStandalone(!androidAutoStandalone) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (androidAutoStandalone) "Apagar Android Auto" else "Iniciar Android Auto", maxLines = 1)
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
        // La densidad que Android Auto anuncia a la unidad principal: el defecto es el dpi real
        // del panel (320); anunciado 160, AA dimensiona la UI para un cristal de ~9" y en el
        // panel de 3.7" se lee pequeña. Surte efecto **al conectar**: las capacidades se
        // anuncian al dialar, la sesión en marcha no se re-anuncia.
        val dpi by KoveState.androidAutoDpi.collectAsState()
        Text("Densidad de Android Auto (se aplica al conectar)", fontSize = KoveSp.BODY.sp)
        Row(
            horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
            modifier = Modifier
                .remoteUiTarget(RemoteUiKeys.ANDROID_AUTO_DPI, "Densidad de Android Auto $dpi dpi") {
                    act.onAndroidAutoDpi(KoveState.nextAndroidAutoDpi(dpi))
                }
                .remoteUiRing(RemoteUiKeys.ANDROID_AUTO_DPI, KoveShape.CHIP.dp),
        ) {
            KoveState.androidAutoDpiChoices.forEach { choice ->
                KoveChipShell(
                    selected = dpi == choice,
                    modifier = Modifier
                        .clickable { act.onAndroidAutoDpi(choice) }
                        .height(KoveSize.CHIP_ROW.dp)
                        .padding(horizontal = KoveSpace.MD.dp),
                ) {
                    Text("$choice", fontSize = KoveSp.BODY.sp)
                }
            }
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