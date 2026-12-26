package es.penlopjo.kovenav.ui

import androidx.compose.foundation.Canvas
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.ElevationProfile
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.ui.theme.KoveSp


/** Todo T3.1: el perfil de altitud de la ruta — gráfica y desnivel. El dato llega
 *  hecho de [KoveRuntime.elevationProfile] (lo calcula [es.penlopjo.kovenav.core.ElevationWatcher]
 *  cuando cambia la ruta: desde el `<ele>` del GPX o, si falta, de Valhalla `/height`).
 *  Superficie de solo lectura: no registra clave de anillo (norma dura 2). Mientras no hay nada
 *  o el servidor calcula, la pantalla lo dice con palabras — nunca una gráfica inventada. */
@Composable
internal fun ElevationSection() {
    val profile by KoveRuntime.elevationProfile.collectAsState()
    val busy by KoveRuntime.elevationBusy.collectAsState()
    // Pedida del rider 2026-12-26: el perfil dice de qué carretera sale, colgando de la fila
    // elegida (el mismo estado que pinta las filas y pide el tiempo).
    val legal by KoveState.legalPathsOnly.collectAsState()
    val variants by KoveState.routeVariants.collectAsState()
    val plan by KoveState.osmPlan.collectAsState()
    val selected by KoveState.selectedRow.collectAsState()
    val picked = RouteFamily.rowsOf(legal, variants, plan, selected).firstOrNull { it.index == selected }
    Section("Perfil de altitud") {
        val p = profile
        if (p == null) {
            Text(
                text = if (busy) {
                    "Calculando el perfil…"
                } else {
                    "Sin ruta dibujada: pulsa «Calcular ruta» y el perfil sale de la ruta elegida."
                },
                color = kovePalNow().soft,
                fontSize = KoveSp.BODY.sp,
            )
        } else {
            Text(
                text = if (picked != null) {
                    "De la ruta elegida: ${picked.km} km · ${picked.label}"
                } else {
                    "Del trazado de la ruta"
                },
                color = kovePalNow().soft,
                fontSize = KoveSp.META.sp,
            )
            ElevationGraph(p, Modifier.fillMaxWidth().height(120.dp))
            val maxM = p.samples.maxOf { it.meters }
            Text(
                text = "Sube %.0f m · baja %.0f m · máximo %.0f m"
                    .format(p.ascentM, p.descentM, maxM),
                color = kovePalNow().ink,
                fontSize = KoveSp.BODY.sp,
            )
        }
    }
}

/** La gráfica: altitud contra km acumulados. Dibujo puro — la regla ([ElevationProfile]) ya
 *  redujo los puntos y contó el desnivel; la gráfica pinta lo que recibe. Línea cian y relleno
 *  al 20 % de cian (`accent`/`accentSoft` de la paleta): un color en los dos modos (norma dura
 *  1: sin literales). */
@Composable
private fun ElevationGraph(p: ElevationProfile.Profile, modifier: Modifier = Modifier) {
    val pal = kovePalNow()
    Canvas(modifier) {
        val s = p.samples
        if (s.size < 2) return@Canvas
        val minM = s.minOf { it.meters }
        val maxM = s.maxOf { it.meters }
        val spanM = (maxM - minM).coerceAtLeast(1.0)
        val maxKm = s.last().km.coerceAtLeast(0.001)
        val x = { km: Double -> (km / maxKm * size.width).toFloat() }
        val y = { m: Double -> (size.height - ((m - minM) / spanM * size.height)).toFloat() }
        val line = Path().apply {
            moveTo(x(s[0].km), y(s[0].meters))
            for (i in 1 until s.size) lineTo(x(s[i].km), y(s[i].meters))
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(x(s.last().km), size.height)
            lineTo(x(s[0].km), size.height)
            close()
        }
        drawPath(fill, pal.accentSoft)
        drawPath(line, pal.accent, style = Stroke(width = 2.dp.toPx()))
        // El contexto que el rider pidió el 2026-12-26: en qué altura está cada parada — un punto
        // sobre la línea y su nombre con los metros, para no adivinarlo leyendo la curva.
        val paint = android.graphics.Paint().apply {
            color = pal.ink.toArgb()
            textSize = with(density) { 10.sp.toPx() }
        }
        val usedTy = mutableListOf<Float>()
        for (m in p.marks) {
            val mx = x(m.km)
            val my = y(m.meters)
            drawCircle(pal.accent, radius = 3.dp.toPx(), center = Offset(mx, my))
            val label = "${m.label} · %.0f m".format(m.meters)
            val tw = paint.measureText(label)
            val tx = mx.coerceAtLeast(2f).coerceAtMost(size.width - tw - 2f)
            // Dos paradas al mismo sitio (el inicio y la «vuelta al inicio») ponerían sus
            // etiquetas encima: la siguiente se apila un renglón, hacia abajo si la marca cuelga
            // arriba y hacia arriba si cuelga del suelo de la gráfica.
            val above = my > size.height * 0.55f
            var ty = if (above) my - 8.dp.toPx() else my - 6.dp.toPx()
            while (usedTy.any { kotlin.math.abs(it - ty) < paint.textSize + 2f }) {
                ty = if (above) ty - (paint.textSize + 4f) else ty + (paint.textSize + 4f)
            }
            ty = ty.coerceIn(paint.textSize, size.height - 2f)
            usedTy.add(ty)
            drawContext.canvas.nativeCanvas.drawText(label, tx, ty, paint)
        }
    }
}
