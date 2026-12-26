package es.penlopjo.kovenav.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RemoteUiKeys
import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.RoundTripPlanner
import es.penlopjo.kovenav.core.rideFix
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace

/**
 * **Ruta circular** (Todo T3.2, receta B del rider: pantalla propia del menú): km y sentido,
 * «Calcular» mide la vuelta al origen desde la posición del rider y «Usar» la pone en la carta.
 * Sale de `PhoneUi.kt` por la regla dura 9 (una pantalla del rider = un fichero).
 *
 * Las reglas viven en core ([RoundTrip] geometría pura y [RoundTripPlanner] el bucle de radio):
 * aquí solo se pintan y se registran sus claves (`rt/…`, sólo de teléfono — el menú nunca se
 * espeja). La vista previa se lee de [KoveRuntime.roundTrip] (norma dura 3: la pantalla no
 * guarda la vuelta, la lee) y nada se escribe en la carta hasta que «Usar» pasa por
 * [RouteOps.replaceRoute] (norma dura 6).
 *
 * Los km escritos y el sentido viven en [PhoneUiForm] (el formulario sobrevive al cambio de
 * pantalla). Los botones se registran **siempre y habilitados** (norma dura 2): sin posición o
 * con km inválidos la puerta lo dice en el log — un botón deshabilitado con anillo encima sería
 * una pulsación que no responde.
 */
@Composable
internal fun PhoneUiRoundTripScreen(
    form: PhoneUiForm,
) {
    var screen by form.screen
    val context = LocalContext.current
    // La posición, la vista previa y el busy se leen del estado compartido (norma dura 3). La
    // puerta lee el punto pegado a la carretera y, si la carta nunca se abrió, el GPS crudo
    // (`rideFix`, la fuente de posición de la app): sin esto la circular exigía tener el mapa
    // abierto antes de pulsar «Calcular» (medido en el emulador 2026-12-26).
    val position by KoveState.position.collectAsState()
    val ride by rideFix.collectAsState()
    val log by KoveLog.lines.collectAsState()
    val preview by KoveRuntime.roundTrip.collectAsState()
    val busy by KoveRuntime.roundTripBusy.collectAsState()
    TopBar("Ruta circular", { screen = PhoneUiScreen.Main })

    // La puerta «Calcular»: sin posición lo dice en el log (el botón sigue habilitado); los km
    // inválidos los registra [RoundTripPlanner.run].
    val calcAction: () -> Unit = {
        val pos = position ?: ride?.let { LatLng(it.lat, it.lng) }
        if (pos == null) {
            KoveLog.add("circular", "aún no hay posición: la ruta circular necesita tu posición")
        } else {
            val km = form.roundTripKm.value.replace(',', '.').toDoubleOrNull() ?: 0.0
            RoundTripPlanner.run(pos.latitude to pos.longitude, km, form.roundTripClockwise.value)
        }
    }
    val useAction: () -> Unit = {
        // TEMPORAL (depuración 2026-12-26): la carta se escribía sola ~11 s después de la
        // vista previa sin toque del rider; la pila dice quién llama a «Usar».
        KoveLog.add(
            "circular",
            "DBG usar: " + Thread.currentThread().stackTrace.take(8)
                .joinToString(" | ") { "${it.className}.${it.methodName}:${it.lineNumber}" },
        )
        val p = preview
        if (p != null && RouteOps.replaceRoute(context, p.pins, "la circular")) {
            // El aviso del bucle (checklist de T3.2): revisado `OsmRecalc`/`OsmNav.stopsOf` —
            // proyectan las paradas por km sobre el polyline y en una vuelta pueden caer en la
            // paso equivocado; el SDK puede trazar otro camino entre los puntos y anunciarlos.
            KoveLog.add("circular", "en un bucle la guía puede anunciar los puntos del círculo como paradas")
            KoveRuntime.roundTrip.value = null
            screen = PhoneUiScreen.Main
        }
    }

    Section("La vuelta") {
        val kmFocus = remember { FocusRequester() }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
        ) {
            TextField(
                value = form.roundTripKm.value,
                onValueChange = { form.roundTripKm.value = it },
                label = { Text("Km de la vuelta") },
                modifier = Modifier
                    .weight(1f)
                    .remoteUiTarget(RemoteUiKeys.RT_KM_FIELD, "Km de la vuelta", { kmFocus.requestFocus() })
                    .focusRequester(kmFocus)
                    .remoteUiRing(RemoteUiKeys.RT_KM_FIELD, KoveShape.FIELD.dp),
            )
            Button(
                onClick = calcAction,
                modifier = Modifier
                    .remoteUiTarget(RemoteUiKeys.RT_CALC, "Calcular la ruta circular", calcAction)
                    .remoteUiRing(RemoteUiKeys.RT_CALC, KoveShape.FIELD.dp),
            ) { Text("Calcular") }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
        ) {
            OutlinedButton(
                onClick = { form.roundTripClockwise.value = !form.roundTripClockwise.value },
                modifier = Modifier
                    .remoteUiTarget(
                        RemoteUiKeys.RT_DIRECTION,
                        "Sentido de la vuelta",
                        { form.roundTripClockwise.value = !form.roundTripClockwise.value },
                    )
                    .remoteUiRing(RemoteUiKeys.RT_DIRECTION, KoveShape.FIELD.dp),
            ) { Text(if (form.roundTripClockwise.value) "Horario" else "Antihorario") }
            Text(
                if (form.roundTripClockwise.value) {
                    "Saliendo hacia la derecha, volviendo al mismo punto."
                } else {
                    "Saliendo hacia la izquierda, volviendo al mismo punto."
                },
                fontSize = KoveSp.META.sp,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            "La vuelta sale de tu posición actual y termina en el mismo punto: la carta queda Salida → Punto 1 → Punto 2 → Salida.",
            fontSize = KoveSp.META.sp,
        )
    }

    Section("Vista previa") {
        val p = preview
        when {
            busy -> Text("Midiendo la vuelta…", fontSize = KoveSp.BODY.sp)
            p == null -> Column(verticalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp)) {
                Text(
                    "«Calcular» mide la vuelta con el router; si no queda en ±15 %, ajusta el radio " +
                        "(hasta 4 intentos, sin abusar del servidor).",
                    fontSize = KoveSp.META.sp,
                )
                // La última línea «circular» del log: el porqué de la vuelta que no salió se ve
                // aquí mismo, no solo en Registro (el rider pulsaba «Calcular» y no veía nada
                // cambiar; medido en el emulador 2026-12-26).
                log.lastOrNull { " circular: " in it }?.let {
                    Text(it, fontSize = KoveSp.META.sp, fontFamily = FontFamily.Monospace)
                }
            }
            else -> {
                Text(
                    "%.1f km · %d min · %d intento(s)".format(p.km, p.seconds / 60, p.tries),
                    fontWeight = FontWeight.Bold,
                    fontSize = KoveSp.CARD.sp,
                )
                Text(
                    "La guía puede anunciar los puntos del círculo como paradas: el SDK traza su " +
                        "propio camino entre los puntos.",
                    fontSize = KoveSp.META.sp,
                )
                Button(
                    onClick = useAction,
                    modifier = Modifier
                        .remoteUiTarget(RemoteUiKeys.RT_USE, "Usar la ruta circular", useAction)
                        .remoteUiRing(RemoteUiKeys.RT_USE, KoveShape.FIELD.dp),
                ) { Text("Usar") }
            }
        }
    }
}