package es.penlopjo.kovenav.debug

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.CamSnap
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.mirror.TftFrameSource
import es.penlopjo.kovenav.mirror.TftMapSource
import es.penlopjo.kovenav.mirror.TftPanelOverlay
import es.penlopjo.kovenav.mirror.stopFetching
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.ServerSocket
import java.net.Socket

/**
 * Puerta de banco para **ver el frame de la TFT en el PC sin la pantalla de la moto**: compone el
 * cuadro (el mismo `TftFrameSource.compose()` que alimenta al encoder) y lo manda por TCP en PNG,
 * para que `tools/tft-stream-client.py` lo pinte en vivo tras un `adb forward tcp:PUERTO tcp:PUERTO`.
 *
 * Solo de debug (la clase vive en `src/debug`, no se compila en release) y apagada por defecto: el
 * broadcast `DEBUG_TFT_STREAM` la arranca y `DEBUG_TFT_STREAM_STOP` la para. El stream **no toca el
 * encoder ni el servicio**: monta su propia panel + mapa + fuente de cuadro (como el banco `paintBench`)
 * y lee los mismos globales (`KoveState`, `CameraMirror`), así que la imagen refleja el estado
 * actual y los cambios de pintado de P5 sin necesidad de la moto.
 *
 * Formato del cable: por frame, una longitud entera de 4 bytes (big-endian) seguida de los bytes del
 * PNG. Se liga a **127.0.0.1**, así que sólo es alcanzable por `adb forward` (USB) y no queda expuesta
 * en el WiFi del teléfono.
 */
object TftFrameStream {
    private const val TAG = "banco"
    private const val W = 600
    private const val H = 1024

    /** Techo de cadencia (~10 fps); en la práctica manda compose+PNG, que son los caros. */
    private const val FRAME_BUDGET_MS = 100L

    @Volatile private var running = false
    private var server: ServerSocket? = null
    private var thread: Thread? = null

    /** Arranca el stream en un hilo propio (el receiver corre en el hilo principal). */
    fun start(context: Context, port: Int) {
        if (running) {
            KoveLog.add(TAG, "el stream del frame de la TFT ya está en marcha en el puerto $port")
            return
        }
        running = true
        val app = context.applicationContext
        thread = Thread({ streamLoop(app, port) }, "tft-stream").also { it.start() }
        KoveLog.add(TAG, "stream del frame de la TFT arrancado en el puerto $port · adb forward tcp:$port tcp:$port")
    }

    /** Para el stream: cierra el servidor, despierta el hilo y limpia. */
    fun stop() {
        if (!running) {
            KoveLog.add(TAG, "no hay ningún stream del frame de la TFT que parar")
            return
        }
        running = false
        runCatching { server?.close() }
        server = null
        thread?.interrupt()
        thread = null
        KoveLog.add(TAG, "stream del frame de la TFT parado")
    }

    private fun streamLoop(app: Context, port: Int) {
        var socket: Socket? = null
        var ms: TftMapSource? = null
        try {
            // La panel del banco con la densidad de la TFT (320 dpi), como `paintBench`: teselas y
            // letras se miden en la densidad del panel, no en la del teléfono.
            val ctx = app.createConfigurationContext(
                android.content.res.Configuration().apply { densityDpi = 320 },
            )
            val panel = TftPanelOverlay(ctx)
            val map = TftMapSource(app, W, H)
            ms = map
            val src = TftFrameSource(panel, map, W, H)
            // La cámara ya publicada (posición real) si la hay; si no, la del banco (Madrid), para
            // que siempre haya imagen que pintor.
            if (CameraMirror.panelCam.value == null) {
                CameraMirror.publishPanel(
                    CamSnap(40.4164, -3.7028, 15.0f, 0f, 0f, CameraMirror.FROM_PANEL), true,
                )
            }
            val layer = KoveState.mapType.value
            val cam = CameraMirror.panelCam.value
            // Calentar las teselas una vez (el primer cuadro saldría en gris): compone y espera a que
            // la caché conteste, como `paintBench`, con techo de 12 s.
            if (cam != null) {
                val cells = map.boxCells(cam.lat, cam.lng, cam.zoom.toDouble(), layer, cam.bearing)
                val t0 = SystemClock.elapsedRealtime()
                var cached = map.countCached(cam.lat, cam.lng, cam.zoom.toDouble(), layer, cam.bearing)
                while (cached < cells && SystemClock.elapsedRealtime() - t0 < 12_000 && running) {
                    Thread.sleep(300)
                    cached = map.countCached(cam.lat, cam.lng, cam.zoom.toDouble(), layer, cam.bearing)
                }
                KoveLog.add(TAG, "stream calentado: $cached de $cells teselas · capa $layer")
            }
            // El servidor se liga al loopback: sólo se le llega por `adb forward` (USB).
            val srv = ServerSocket(port, 1, java.net.InetAddress.getByName("127.0.0.1"))
            server = srv
            KoveLog.add(TAG, "el stream espera cliente en 127.0.0.1:$port")
            val baos = ByteArrayOutputStream()
            // Acepta clientes en bucle: cerrar y reabrir la ventana del cliente (o que se caa la
            // conexión) no exige re-mandar el broadcast, porque el banco se usa iterando. `accept`
            // bloquea; un `stop()` cierra el server y despierta esta llamada con excepción.
            while (running) {
                val s = srv.accept()
                socket = s
                var sent = 0L
                KoveLog.add(TAG, "cliente del PC conectado: mandando frames")
                try {
                    val out = DataOutputStream(s.getOutputStream())
                    while (running && !s.isClosed) {
                        val t0 = SystemClock.elapsedRealtime()
                        // El bitmap es el campo compartido de la fuente: **no se recicla** (se reutiliza
                        // en el siguiente compose). El bucle es secuencial, así que no hay carrera.
                        val bmp: Bitmap = src.compose()
                        baos.reset()
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
                        val bytes = baos.toByteArray()
                        out.writeInt(bytes.size)
                        out.write(bytes)
                        out.flush()
                        sent++
                        val rest = FRAME_BUDGET_MS - (SystemClock.elapsedRealtime() - t0)
                        if (rest > 0) Thread.sleep(rest)
                    }
                } catch (e: Exception) {
                    // El cliente se fue (cerró la ventana o se cayó el cable): normal en el banco, se
                    // sigue esperando al siguiente.
                } finally {
                    runCatching { socket?.close() }
                    socket = null
                    KoveLog.add(TAG, "cliente del PC desconectado: $sent frames en esta sesión")
                }
            }
            KoveLog.add(TAG, "stream terminado")
        } catch (e: Exception) {
            // Si `running` sigue en true, el corte es del lado del cliente (desconectó) o un fallo;
            // si está en false, es un `stop()` normal y ya se registró.
            if (running) {
                KoveLog.add(TAG, "stream del frame de la TFT cortado: ${e.javaClass.simpleName}: ${e.message}")
            }
        } finally {
            runCatching { socket?.close() }
            runCatching { server?.close() }
            runCatching { ms?.stopFetching() }
            server = null
            running = false
        }
    }
}