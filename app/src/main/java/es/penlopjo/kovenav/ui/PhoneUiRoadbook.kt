package es.penlopjo.kovenav.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.RoadbookStore
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSp

/**
 * **Roadbook (rally)** (la sección de la pantalla «Rutas y tracks»; Todo T4.2, lote 2b): la
 * puerta de carga y vaciado de la tira OpenRally y su estado. Sale por la regla dura 9 (una
 * sección = su fichero), igual que [RoutesTracksSection] y [RoutesLibrarySection].
 *
 * El estado se lee de [RoadbookStore.book] (norma dura 3: la pantalla no guarda la tira, la
 * lee; el mismo Flow que pintará la TFT en el lote 2d). Los botones **no llevan clave de anillo
 * todavía**: cargar o vaciar un roadbook se hace parado, con el dedo; las claves de desplazar la
 * tira llegan con el lote 2c/2d, cuando la TFT pinte la tira y el mando tenga algo que mover.
 * La confirmación del `Vaciar` vive en `remember`: al salir de la pantalla se cae.
 */
@Composable
internal fun RoadbookSection(act: PhoneUiActions) {
    val book by RoadbookStore.book.collectAsState()
    var confirming by remember { mutableStateOf(false) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { act.onImportRoadbookUri(it) }
    }

    Section("Roadbook (rally)") {
        Text(
            "Tira OpenRally para leer la ruta como en un rally: filas con distancia, tulipán y " +
                "nota. Carga un GPX con extensiones openrally: y se pinta en el móvil y en la TFT. " +
                "Un track normal no es un roadbook y se rechaza.",
            fontSize = KoveSp.META.sp,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
        ) {
            val loadAction: () -> Unit = { importLauncher.launch(arrayOf("*/*")) }
            Button(onClick = loadAction, modifier = Modifier.fillMaxWidth().weight(1f)) {
                Text(if (book == null) "Cargar roadbook" else "Sustituir roadbook")
            }
            if (book != null && !confirming) {
                OutlinedButton(
                    onClick = { confirming = true },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                ) { Text("Vaciar") }
            }
            if (confirming) {
                OutlinedButton(
                    onClick = { confirming = false; act.onClearRoadbook() },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                ) { Text("¿Seguro? Sí, vaciar") }
            }
        }
        val b = book
        if (b == null) {
            Text(
                "Aún no hay roadbook: carga un GPX OpenRally de arriba.",
                fontSize = KoveSp.BODY.sp,
            )
        } else {
            val units = if (b.units == "statute") "mi" else "km"
            Text(
                "${b.rows.size} fila(s) · total ${b.total ?: 0.0} $units · " +
                    "la tira se lee en orden de fichero",
                fontSize = KoveSp.BODY.sp,
            )
            // La ventana de la tira (filas pintadas, avance por GPS y corrección manual) es el
            // lote 2c: aquí solo vive el estado y sus puertas.
        }
    }
}