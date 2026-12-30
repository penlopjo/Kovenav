package es.penlopjo.kovenav.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.CamSnap
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapLayers
import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.mirror.TftMapSource
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * La ortofoto PNOA en el móvil (lote 2 del rider, 2026-12-30): el lienzo ráster dentro del
 * motor OSM. La carta mapsforge se queda guardada; esta vista pinta teselas del WMTS del IGN
 * ([OrtoSource]) con la misma cola y caché que la TFT ([TftMapSource]), y paga el espejo con su
 * `CamSnap` (el mismo contrato que [CameraMirror.PhoneMirror]), así que los botones de cámara y
 * la TFT pintan el mismo mundo que en la carta.
 *
 * Receta D: si el WMTS no contesta, las teselas que faltan simplemente no se pintan y el fondo
 * queda vacío sobre el color de la carta; el fallo lo cuenta la línea de log del fetch, no una
 * pantalla de error.
 */
@Composable
internal fun PhoneOsmOrtoMap(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var cam by remember { mutableStateOf<CamSnap?>(null) }
    val mirror = remember { OsmOrtoMirror { cam = it } }
    // La primera posición del rider abre el lienzo sobre ella: la foto sin centro es lienzo vacío.
    LaunchedEffect(Unit) {
        while (cam == null) {
            val pos = KoveState.position.value
            if (pos != null) cam = CamSnap(pos.latitude, pos.longitude, 15f, 0f, 0f, 0)
            delay(100)
        }
    }
    var w by remember { mutableStateOf(0) }
    var h by remember { mutableStateOf(0) }
    // El espejo del móvil: el mismo lazo que publica la carta OSM cada 100 ms; el enganche se
    // suelta al salir (el contrato es el de [CameraMirror.PhoneMirror]).
    LaunchedEffect(Unit) {
        CameraMirror.attachPhone(mirror)
        try {
            while (currentCoroutineContext().isActive) {
                val s = cam
                if (s != null) CameraMirror.publishPhone(s, false)
                delay(100)
            }
        } finally {
            CameraMirror.detachPhone()
        }
    }
    Box(modifier = modifier.fillMaxSize().onGloballyPositioned { sz ->
        w = sz.size.width
        h = sz.size.height
    }) {
        val src = remember(w, h) { if (w > 0 && h > 0) TftMapSource(ctx, w, h) else null }
        val c = cam
        LaunchedEffect(c, src) {
            if (c != null && src != null) {
                src.request(c.lat, c.lng, c.zoom.toDouble(), MapLayers.ORTO_MAP_TYPE, c.bearing, w / 2f, h / 2f)
            }
        }
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(c) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val cur = cam ?: return@detectTransformGestures
                        val z = (cur.zoom / zoom).coerceIn(3f, 19f)
                        val dLat = (-pan.y / 256.0) * 360.0 / (1 shl z.toInt())
                        val dLng = (-pan.x / 256.0) * 360.0 / (1 shl z.toInt())
                        cam = cur.copy(
                            lat = (cur.lat + dLat).coerceIn(-85.0, 85.0),
                            lng = cur.lng + dLng,
                            zoom = z,
                        )
                    }
                },
        ) {
            if (c != null && src != null) {
                src.drawTiles(
                    drawContext.canvas.nativeCanvas, c.lat, c.lng, c.zoom.toDouble(), MapLayers.ORTO_MAP_TYPE,
                    c.bearing, size.width / 2f, size.height / 2f,
                )
            }
        }
        // La atribución viaja con la foto: IGN PNOA es CC-BY y el pie lo pinta la superficie.
        Text(
            "Ortofoto: IGN PNOA · CC-BY",
            fontSize = 10.sp,
            color = Color.White,
            modifier = Modifier.padding(6.dp),
        )
    }
}

/** El espejo del lienzo ortofoto: misma mesa que la carta OSM paga al espejo. */
private class OsmOrtoMirror(private val set: (CamSnap) -> Unit) : CameraMirror.PhoneMirror {
    @Volatile private var cam: CamSnap? = null

    override fun snap(): CamSnap? = cam

    override fun move(s: CamSnap) {
        cam = s
        set(s)
    }

    override fun zoom(inZoom: Boolean) {
        val c = cam ?: return
        cam = c.copy(zoom = (c.zoom + if (inZoom) 1 else -1).coerceIn(3f, 19f))
        set(cam!!)
    }

    override fun recenter(pos: LatLng) {
        val c = cam
        cam = CamSnap(pos.latitude, pos.longitude, c?.zoom ?: 15f, c?.bearing ?: 0f, 0f, 0)
        cam?.let { set(it) }
        KoveLog.add("map", "ENTER centra la ortofoto en el rider")
    }

    override fun adoptFraming(s: CamSnap, usable: Boolean, target: LatLng, zoom: Float) {
        val v = if (usable) s else s.copy(lat = target.latitude, lng = target.longitude, zoom = zoom)
        cam = v
        set(v)
    }

    override fun armFollow(zoom: Float) {
        // La ortofoto no sigue ruta sola: el seguidor vive en la carta; aquí el encuadre manda.
    }
}