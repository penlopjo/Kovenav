package es.penlopjo.kovenav.debug

import android.content.Context
import android.graphics.Bitmap
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.mirror.debugFrameTap
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Puerta de banco para **ver en el PC el cuadro que de verdad se manda a la TFT**. En vez de montar una
 * réplica (que divergía: cámara del banco en Madrid, teselas frías), se pinza el frame que el latido del
 * espejo mete en el encoder — la pinza [`debugFrameTap`][es.penlopjo.kovenav.mirror.debugFrameTap] de
 * `MirrorPaintLoop` — y se reenvía por TCP en PNG, para que `tools/tft-stream-client.py` lo pinte en vivo
 * tras un `adb forward tcp:PUERTO tcp:PUERTO`.
 *
 * Así el PC es **fiel**: muestra exactamente lo que recibe la moto (el camino `pintado`, la panel Kove que
 * compone la app), con la cadencia real de sus cambios — un cuadro nuevo sólo cuando algo cambió, que es
 * justo lo que sube al encoder. Requiere el banco del espejo arrancado: la puerta `DEBUG_TFT_STREAM` lo
 * arranca con `benchPaint`; sin cuadros del latido no hay nada que reenviar y el cliente se queda con el
 * último que recibió.
 *
 * Solo de debug (la clase vive en `src/debug`, no se compila en release) y apagada por defecto: el
 * broadcast `DEBUG_TFT_STREAM` la arranca y `DEBUG_TFT_STREAM_STOP` la para. Se liga a **127.0.0.1**, así
 * que sólo es alcanzable por `adb forward` (USB) y no queda expuesta en el WiFi del teléfono.
 *
 * Formato del cable: por frame, una longitud entera de 4 bytes (big-endian) seguida de los bytes del PNG.
 */
object TftFrameStream {
    private const val TAG = "banco"

    /** La sonda de desconexión pauta el bucle de envío: `read()` espera esto y, si el cliente sigue
     *  vivo, da timeout; si se fue, devuelve -1 o lanza. Acota cuánto espera un cuadro para salir y
     *  lo rápido que se nota un cliente que se cayó sin cerrar en limpio. */
    private const val PROBE_MS = 100

    @Volatile private var running = false
    private var server: ServerSocket? = null
    private var thread: Thread? = null

    /** El cuadro más reciente que el latido del espejo mandó al encoder. Lo escribe la pinza (hilo del
     *  pintado) como **copia** — el cuadro del latido es un campo compartido que el siguiente tick
     *  reutiliza, así que nunca se retiene la referencia viva. Lo lee el bucle de envío. */
    @Volatile private var latestFrame: Bitmap? = null

    /** Sube con cada cuadro nuevo; el bucle de envío sólo manda cuando cambia (framing fiel, sin reenviar
     *  el mismo cuadro una y otra vez). */
    @Volatile private var frameVersion = 0L

    /** Arranca el stream en un hilo propio (el receiver corre en el hilo principal). */
    fun start(context: Context, port: Int) {
        if (running) {
            KoveLog.add(TAG, "el stream del frame de la TFT ya está en marcha en el puerto $port")
            return
        }
        running = true
        // La pinza: el latido la invoca con el cuadro que entra al encoder. La copia es sincrónica (en el
        // hilo del pintado, antes de que el siguiente tick reuse el campo); en release esto no existe.
        debugFrameTap = { bmp ->
            latestFrame = bmp.copy(Bitmap.Config.ARGB_8888, false)
            frameVersion++
        }
        thread = Thread({ streamLoop(port) }, "tft-stream").also { it.start() }
        KoveLog.add(TAG, "stream del cuadro real arrancado en el puerto $port · adb forward tcp:$port tcp:$port")
    }

    /** Para el stream: suelta la pinza, cierra el servidor, despierta el hilo y limpia. */
    fun stop() {
        if (!running) {
            KoveLog.add(TAG, "no hay ningún stream del frame de la TFT que parar")
            return
        }
        running = false
        debugFrameTap = null
        runCatching { server?.close() }
        server = null
        thread?.interrupt()
        thread = null
        KoveLog.add(TAG, "stream del frame de la TFT parado")
    }

    private fun streamLoop(port: Int) {
        var socket: Socket? = null
        try {
            // El servidor se liga al loopback: sólo se le llega por `adb forward` (USB).
            val srv = ServerSocket(port, 1, InetAddress.getByName("127.0.0.1"))
            server = srv
            KoveLog.add(TAG, "el stream espera cliente en 127.0.0.1:$port")
            val baos = ByteArrayOutputStream()
            // Acepta clientes en bucle: cerrar y reabrir la ventana del cliente no exige re-mandar el
            // broadcast. `accept` bloquea; un `stop()` cierra el server y despierta esta llamada.
            while (running) {
                val s = srv.accept()
                socket = s
                var sent = 0L
                KoveLog.add(TAG, "cliente del PC conectado: mandando el cuadro real del encoder")
                try {
                    val out = DataOutputStream(s.getOutputStream())
                    val input = s.getInputStream()
                    // El cliente sólo recibe, así que `read()` o espera (timeout = vivo) o devuelve -1 /
                    // lanza (el remote se fue). Sin esta sonda, un cliente que se cayó sin cerrar en limpio
                    // nos deja girando en bucle por él para siempre y el siguiente espera en el backlog.
                    s.soTimeout = PROBE_MS
                    var sentVersion = -1L
                    while (running) {
                        try {
                            if (input.read() == -1) break
                        } catch (e: java.net.SocketException) {
                            break // el remote cortó (RST)
                        } catch (e: java.net.SocketTimeoutException) {
                            // sigue vivo: se sigue mirando si hay cuadro nuevo
                        }
                        val v = frameVersion
                        if (v != sentVersion) {
                            val bmp = latestFrame
                            if (bmp != null && !bmp.isRecycled) {
                                baos.reset()
                                bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
                                val bytes = baos.toByteArray()
                                out.writeInt(bytes.size)
                                out.write(bytes)
                                out.flush()
                                sent++
                                sentVersion = v
                            }
                        }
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
            // Si `running` sigue en true, el corte es del lado del cliente o un fallo; si está en false,
            // es un `stop()` normal y ya se registró.
            if (running) {
                KoveLog.add(TAG, "stream del frame de la TFT cortado: ${e.javaClass.simpleName}: ${e.message}")
            }
        } finally {
            debugFrameTap = null
            runCatching { socket?.close() }
            runCatching { server?.close() }
            server = null
            running = false
        }
    }
}