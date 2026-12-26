package es.penlopjo.kovenav.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace

/**
 * **El registro**, pantalla propia del menú: el log de la sesión, que era la última carta de
 * Ajustes. Se abre para diagnosticar la sesión, no para guiar la ruta, así que ya no vive en la
 * forma de Ajustes y tiene su propia puerta en el menú (la tile `Registro` en `PhoneUiMain`).
 *
 * `Ver todo` es el primer peldaño de la escalera de escapes (`menuEscape` en `PhoneUi`): con el log
 * expandido, el primer peldaño lo cierra antes de volver a la raíz del menú. Las puertas
 * `Compartir log` / `Ver todo` / `Vaciar pantalla` son de teléfono (la pantalla no se espeja), y la
 * letra de la carta es la del estado: el número de líneas y la ruta del fichero, no la leyenda de la
 * rotación.
 */
@Composable
internal fun PhoneUiLogScreen(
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
}