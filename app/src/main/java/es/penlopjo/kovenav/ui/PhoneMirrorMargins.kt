package es.penlopjo.kovenav.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MirrorFrame
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp

@Composable
internal fun MirrorMarginControls(onChange: (MirrorFrame.Margins) -> Unit) {
    val margins by KoveState.mirrorMargins.collectAsState()
    MirrorMarginSlider("Cabecera", RemoteUiKeys.SETTINGS_MIRROR_TOP, margins.top) {
        onChange(margins.copy(top = it))
    }
    MirrorMarginSlider("Pie", RemoteUiKeys.SETTINGS_MIRROR_BOTTOM, margins.bottom) {
        onChange(margins.copy(bottom = it))
    }
    Text(
        "Espacio reservado en la TFT para las bandas de la moto. Reducirlo amplía la imagen, " +
            "pero puede ocultar sus extremos. Solo afecta al mirroring.",
        fontSize = KoveSp.META.sp,
        fontFamily = FontFamily.Monospace,
    )
}

@Composable
internal fun MirrorMarginSlider(label: String, key: String, value: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Margen $label", fontSize = KoveSp.BODY.sp, modifier = Modifier.weight(1f))
        Text("$value px", fontSize = KoveSp.BODY.sp, color = kovePalNow().accent)
    }
    Slider(
        value = value.toFloat(),
        onValueChange = { onChange(MirrorFrame.marginOf(it.toInt())) },
        valueRange = 0f..MirrorFrame.MARGIN_MAX.toFloat(),
        steps = MirrorFrame.MARGIN_MAX / MirrorFrame.MARGIN_STEP - 1,
        modifier = Modifier
            .remoteUiTarget(key, "Margen $label $value px", { onChange(MirrorFrame.nextMargin(value)) })
            .remoteUiRing(key, KoveShape.FIELD.dp),
    )
}
