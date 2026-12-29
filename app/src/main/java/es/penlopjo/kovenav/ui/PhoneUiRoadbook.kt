package es.penlopjo.kovenav.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.PdfStripStore
import es.penlopjo.kovenav.core.RoadbookStrip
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
    val pdf by PdfStripStore.strip.collectAsState()
    val pdfOff by PdfStripStore.offsetPt.collectAsState()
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
            // `Generar ruta` (Todo T4.2, lote 3): el roadbook sale de la geometría de la ruta
            // activa; sin ruta la puerta lo dice en su línea de log y no toca la tira.
            OutlinedButton(
                onClick = { act.onGenerateRoadbook() },
                modifier = Modifier.fillMaxWidth().weight(1f),
            ) { Text("Generar ruta") }
            if ((book != null || pdf != null) && !confirming) {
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
        // Lote 5: la tira en PDF (Rodibook y otros) es una página con la tira de imagen y sin
        // capa de texto: el visor pinta rebanadas de [PdfStripStore] (la misma mesa que la TFT)
        // y los ▲/▼ mueven la ventana en puntos de página.
        pdf?.let { s ->
            val bmp = remember(pdfOff, s) { PdfStripStore.render(1080, 1400) }
            Text(
                "Tira en PDF: ${s.widthPt.toInt()}x${s.heightPt.toInt()} pt · ventana en " +
                    "${pdfOff.toInt()} pt · ▲/▼ desplazan la tira",
                fontSize = KoveSp.META.sp,
            )
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Tira del roadbook en PDF",
                    modifier = Modifier.fillMaxWidth().height(420.dp),
                    contentScale = ContentScale.Fit,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
            ) {
                OutlinedButton(
                    onClick = { act.onPdfShift(-300) },
                    modifier = Modifier.weight(1f),
                ) { Text("▲ anterior") }
                OutlinedButton(
                    onClick = { act.onPdfShift(300) },
                    modifier = Modifier.weight(1f),
                ) { Text("siguiente ▼") }
            }
        }
        val b = book
        if (b == null && pdf == null) {
            Text(
                "Aún no hay roadbook: carga un GPX OpenRally o un PDF de tira de arriba.",
                fontSize = KoveSp.BODY.sp,
            )
        } else if (b != null) {
            // La tira se pinta desde la mesa del store (norma dura 3): el índice del GPS y la
            // corrección manual son los mismos Flows que leerá la TFT en el lote 2d; la pantalla
            // no guarda copia, los lee y recorta la ventana con las reglas de RoadbookStrip.
            val units = if (b.units == "statute") "mi" else "km"
            val gps by RoadbookStore.gpsIndex.collectAsState()
            val off by RoadbookStore.manualOffset.collectAsState()
            val eff = RoadbookStrip.effectiveIndex(gps, off, b.rows.size)
            val first = (eff - 1).coerceIn(0, (b.rows.size - 1).coerceAtLeast(0))
            val window = RoadbookStrip.visibleWindow(b.rows, first, 5)
            val next = RoadbookStrip.nextRow(b.rows, eff)
            Text(
                "Fila ${eff + 1}/${b.rows.size} · ${b.rows[eff].distance} $units" +
                    (next?.let { " · siguiente: ${it.distance} $units" } ?: " · fin de la tira"),
                fontSize = KoveSp.BODY.sp,
            )
            if (off != 0) {
                Text(
                    "Corrección manual: ${if (off > 0) "+" else ""}$off fila(s) sobre el GPS.",
                    fontSize = KoveSp.META.sp,
                )
            }
            if (next != null && !RoadbookStrip.hasCoords(next)) {
                Text(
                    "La siguiente fila no lleva coordenadas: se sigue a mano, el GPS no avanza " +
                        "solo hasta que el fichero las traiga.",
                    fontSize = KoveSp.META.sp,
                )
            }
            window.forEachIndexed { i, row ->
                val isCurrent = first + i == eff
                val label = RoadbookStrip.labelOf(row).ifEmpty { "—" }
                Text(
                    (if (isCurrent) "▸ " else "   ") + "${row.distance} $units · $label",
                    fontSize = KoveSp.BODY.sp,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
            ) {
                OutlinedButton(
                    onClick = { act.onShiftRoadbookRow(-1) },
                    modifier = Modifier.weight(1f),
                ) { Text("▲ anterior") }
                OutlinedButton(
                    onClick = { act.onShiftRoadbookRow(1) },
                    modifier = Modifier.weight(1f),
                ) { Text("siguiente ▼") }
                if (off != 0) {
                    OutlinedButton(
                        onClick = { act.onShiftRoadbookRow(-off) },
                        modifier = Modifier.weight(1f),
                    ) { Text("↺ GPS") }
                }
            }
        }
    }
}