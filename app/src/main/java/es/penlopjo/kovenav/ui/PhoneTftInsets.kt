package es.penlopjo.kovenav.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.TftInsetsStore
import es.penlopjo.kovenav.core.TftVisibleArea
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp

@Composable
internal fun TftInsetControls() {
    val context = LocalContext.current
    val insets by KoveState.tftVisibleInsets.collectAsState()
    TftInsetSlider("Superior", RemoteUiKeys.SETTINGS_TFT_TOP, insets.top) {
        TftInsetsStore.set(context, insets.copy(top = it))
    }
    TftInsetSlider("Inferior", RemoteUiKeys.SETTINGS_TFT_BOTTOM, insets.bottom) {
        TftInsetsStore.set(context, insets.copy(bottom = it))
    }
    val reset = { TftInsetsStore.set(context, TftVisibleArea.Insets()) }
    OutlinedButton(
        onClick = reset,
        modifier = Modifier
            .remoteUiTarget(RemoteUiKeys.SETTINGS_TFT_RESET, "Restablecer franjas de la TFT", reset)
            .remoteUiRing(RemoteUiKeys.SETTINGS_TFT_RESET, KoveShape.FIELD.dp),
    ) { Text("Restablecer franjas") }
    Text("Solo afecta al mapa propio de la TFT, no al mirroring.", fontSize = KoveSp.META.sp)
}

@Composable
private fun TftInsetSlider(label: String, key: String, value: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Franja $label", fontSize = KoveSp.BODY.sp, modifier = Modifier.weight(1f))
        Text("$value px", fontSize = KoveSp.BODY.sp, color = kovePalNow().accent)
    }
    Slider(
        value = value.toFloat(),
        onValueChange = { onChange(it.toInt()) },
        valueRange = 0f..TftVisibleArea.MAX_INSET_PX.toFloat(),
        steps = TftVisibleArea.MAX_INSET_PX - 1,
        modifier = Modifier
            .remoteUiTarget(key, "Franja $label $value px", { onChange(TftVisibleArea.nextInset(value)) })
            .remoteUiRing(key, KoveShape.FIELD.dp),
    )
}
