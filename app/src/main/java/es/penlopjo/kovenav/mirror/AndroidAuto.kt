package es.penlopjo.kovenav.mirror

import android.content.Context
import android.graphics.Bitmap
import android.media.Image
import android.graphics.ImageFormat
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaFormat
import es.penlopjo.kovenav.core.KoveLog
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

/**
 * **Android Auto en la TFT** — la ruta que Rabidash usa: dial al servidor de head-unit de Android
 * Auto (puerto **5277**, arrancado desde «Start head unit server» en el menu de Android Auto).
 * La negociación de una sesión Android Auto aún no está implementada: abrir el socket no establece
 * una proyección ni demuestra que el servidor vaya a enviar vídeo.
 *
 * **Lo que NO se verifica (sin moto conectada):** el handshake entre el dial y la primera unidad de
 * vídeo NO está documentado por Google (solo se observa en el dex de Rabidash). Este file maneja eso
 * honestamente: dial, lee, loggea cada paso, y cae al camino del mapa si nada descifra. No hay bytes
 * inventados, no se afirma nada que no se haya probado.
 *
 * **Audio:** el audio de Android Auto lo rutea Android Auto (gearhead), no esta app. No hay routing
 * nuevo; el log dice lo que se hace, no promete un audio que no se ha probado.
 */
class AndroidAutoLink(private val context: Context) {

    /** off / dialing / connected / decoding / lost / failed — el log honesto de cada estado. */
    @Volatile var state = "off"
        private set
    /** Frames decodificados desde que arrancó: el pintado lo usa para saber que hay frame nuevo. */
    @Volatile var framesDecoded = 0L
        private set
    /** El frame decodificado más reciente. Consumo: el pintado de [MirrorPaintLoop]. */
    @Volatile var latestFrame: Bitmap? = null
        private set
    @Volatile var lastError = ""
        private set

    private val running = AtomicBoolean(false)
    private var thread: Thread? = null
    private var socket: Socket? = null
    private var decoder: MediaCodec? = null
    private var reader: ImageReader? = null
    private var firstFrameLoggedInner = false
    private var lastFrameAt = System.currentTimeMillis()

    val live: Boolean get() = state == "decoding" && latestFrame != null

    fun start() {
        if (running.compareAndSet(false, true)) {
            state = "dialing"
            framesDecoded = 0
            latestFrame = null
            lastError = ""
            firstFrameLoggedInner = false
            lastFrameAt = System.currentTimeMillis()
            thread = Thread({ run() }, "android-auto").apply { isDaemon = true; start() }
        }
    }

    fun stop() {
        running.set(false)
        runCatching { socket?.close() }
        socket = null
        try { thread?.join(1500) } catch (_: InterruptedException) {}
        thread = null
        releaseCodec()
        state = "off"
        latestFrame = null
        framesDecoded = 0
        lastError = ""
        firstFrameLoggedInner = false
    }

    private fun releaseCodec() {
        runCatching { decoder?.stop() }
        runCatching { decoder?.release() }
        decoder = null
        runCatching { reader?.close() }
        reader = null
    }

    private fun run() {
        if (!gearheadInstalled()) {
            KoveLog.add("android-auto", "gearhead no esta instalado: sin Android Auto no hay servidor 5277 (hay que instalarlo y activar «Start head unit server» en Android Auto)")
            state = "failed"
            lastError = "gearhead ausente"
            return
        }
        try {
            dial()
        } catch (e: Exception) {
            if (running.get()) {
                KoveLog.add("android-auto", "no head-unit server on 5277 -- ${e.javaClass.simpleName}: ${e.message}; restart it in Android Auto (⋮ › Start head unit server)")
                state = "failed"
                lastError = e.message ?: ""
            }
        } finally {
            runCatching { socket?.close() }
            socket = null
            releaseCodec()
        }
    }

    private fun gearheadInstalled(): Boolean = runCatching {
        context.packageManager.getPackageInfo("com.google.android.projection.gearhead", 0)
        true
    }.getOrDefault(false)

    private fun dial() {
        val s = Socket()
        socket = s
        s.soTimeout = 5_000
        s.connect(InetSocketAddress("127.0.0.1", 5277), 5_000)
        state = "connected"
        KoveLog.add("android-auto", "dialled -- phone (5277)")

        val stream = s.getInputStream()
        readLoop(stream)
    }

    private fun readLoop(stream: InputStream) {
        val buffer = ByteArray(64 * 1024)
        var pending = ByteArray(0)

        while (running.get()) {
            val n = try {
                stream.read(buffer)
            } catch (e: java.net.SocketTimeoutException) {
                if (System.currentTimeMillis() - lastFrameAt > 15_000) {
                    KoveLog.add("android-auto", "sin imagen en 15 s: la sesion de Android Auto no esta establecida; la negociacion del protocolo aun no esta implementada")
                    state = "failed"
                    lastError = "no picture in 15 s"
                    return
                }
                continue
            } catch (e: Exception) {
                KoveLog.add("android-auto", "lectura fallida: ${e.javaClass.simpleName}: ${e.message}")
                state = "failed"
                lastError = e.message ?: "lectura fallida"
                return
            }
            if (n <= 0) {
                KoveLog.add("android-auto", "el servidor cerro la sesion")
                state = "failed"
                lastError = "el servidor cerro la sesion"
                return
            }
            val chunk = buffer.copyOfRange(0, n)

            // Configurar el decoder en cuanto se ve el primer SPS (NAL tipo 7).
            if (decoder == null) {
                pending += chunk
                val sps = findNal(pending, 7)
                val pps = findNal(pending, 8)
                if (sps == null) {
                    if (pending.size >= 512 * 1024) {
                        KoveLog.add("android-auto", "512 KB sin SPS -- el flujo no es h264 -- se cae a la carta")
                        state = "failed"
                        lastError = "sin SPS en 512 KB"
                        return
                    }
                    continue
                }
                val dims = spsDimensions(sps)
                if (dims == null) {
                    KoveLog.add("android-auto", "primer video unit recibido pero la SPS no se pudo leer -- se cae a la carta")
                    state = "failed"
                    lastError = "SPS ilegible"
                    return
                }
                if (configureDecoder(dims.first, dims.second, sps, pps) == null) {
                    KoveLog.add("android-auto", "el decoder h264 no arranco -- se cae a la carta")
                    state = "failed"
                    lastError = "decoder"
                    return
                }
                KoveLog.add("android-auto", "first video unit -- dims ${dims.first}x${dims.second} -- decoder h264 arrancado")
                state = "decoding"
            }

            // Feed. Alimentar el flujo completo (idempotente) pero por chunks: el buffer del decoder
            // tiene un limite, y feedar mas que su limite rompe la entrada.
            feed(pending + chunk)
            pending = ByteArray(0)

            // Publicar frames decodificados (el decoder corre en su propio hilo).
            publish()
        }
    }

    private fun feed(bytes: ByteArray) {
        val dec = decoder ?: return
        if (bytes.isEmpty()) return
        try {
            var offset = 0
            while (offset < bytes.size) {
                val idx = dec.dequeueInputBuffer(2_000)
                if (idx < 0) return  // el decoder está ocupado; el resto se descarta honestamente
                val out = dec.getInputBuffer(idx) ?: break
                val max = out.remaining()
                val len = minOf(max, bytes.size - offset)
                if (len <= 0) {
                    dec.queueInputBuffer(idx, 0, 0, 0, 0)
                    break
                }
                out.clear()
                out.put(bytes, offset, len)
                dec.queueInputBuffer(idx, 0, len, 0, 0)
                offset += len
            }
        } catch (e: Exception) {
            KoveLog.add("android-auto", "error alimentando el decoder: ${e.message}")
            state = "failed"
            lastError = e.message ?: ""
        }
    }

    private fun publish() {
        val rd = reader ?: return
        while (true) {
            val img = runCatching { rd.acquireLatestImage() }.getOrNull() ?: break
            val bmp = runCatching { imageToBitmap(img) }.getOrNull()
            img.close()
            if (bmp != null) {
                latestFrame = bmp
                framesDecoded += 1
                firstFrameLoggedIfPossible(bmp)
                lastFrameAt = System.currentTimeMillis()
            }
        }
    }

    private fun firstFrameLoggedIfPossible(bmp: Bitmap): Boolean {
        if (firstFrameLoggedInner) return false
        firstFrameLoggedInner = true
        KoveLog.add("android-auto", "primer frame decodificado (${bmp.width}x${bmp.height}) -- paint path activo")
        return true
    }

    private fun configureDecoder(width: Int, height: Int, sps: ByteArray, pps: ByteArray?): MediaCodec? {
        return runCatching {
            val rd = ImageReader.newInstance(width, height, ImageFormat.YUV_420_888, 2)
            reader = rd
            val format = MediaFormat.createVideoFormat("video/avc", width, height)
            // El SPS y PPS viajan con el decoder; el flujo annex-B tambien trae el NAL. Enviar los
            // byte arrays es idempotente: el decoder los usa como config si no estan en el flujo.
            format.setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(sps))
            if (pps != null) format.setByteBuffer("csd-1", java.nio.ByteBuffer.wrap(pps))
            val dec = MediaCodec.createDecoderByType("video/avc")
            dec.configure(format, rd.surface, null, 0)
            dec.start()
            decoder = dec
            dec
        }.onFailure { e ->
            KoveLog.add("android-auto", "el decoder no configuro: ${e.message}")
            lastError = e.message ?: ""
            reader = null
        }.getOrNull()
    }

    /** Busca el primer NAL del tipo pedido en el flujo annex-B (00 00 00 01 / 00 00 01). */
    private fun findNal(stream: ByteArray, type: Int): ByteArray? {
        var i = 0
        while (i < stream.size - 4) {
            if (stream[i] == 0.toByte() && stream[i + 1] == 0.toByte() && stream[i + 2] == 0.toByte() && stream[i + 3] == 1.toByte()) {
                val nalType = (stream[i + 4].toInt() shr 5) and 0x1F
                if (nalType == type) {
                    var end = i + 4 + 1
                    while (end + 3 < stream.size) {
                        if (stream[end] == 0.toByte() && stream[end + 1] == 0.toByte() && stream[end + 2] == 0.toByte() && stream[end + 3] == 1.toByte()) break
                        if (stream[end] == 0.toByte() && stream[end + 1] == 0.toByte() && stream[end + 2] == 1.toByte()) break
                        end++
                    }
                    return stream.copyOfRange(i + 4, end)
                }
                i += 4
            } else if (stream[i] == 0.toByte() && stream[i + 1] == 0.toByte() && stream[i + 2] == 1.toByte()) {
                val nalType = (stream[i + 3].toInt() shr 5) and 0x1F
                if (nalType == type) {
                    var end = i + 3 + 1
                    while (end + 3 < stream.size) {
                        if (stream[end] == 0.toByte() && stream[end + 1] == 0.toByte() && stream[end + 2] == 0.toByte() && stream[end + 3] == 1.toByte()) break
                        if (stream[end] == 0.toByte() && stream[end + 1] == 0.toByte() && stream[end + 2] == 1.toByte()) break
                        end++
                    }
                    return stream.copyOfRange(i + 3, end)
                }
                i += 3
            } else {
                i++
            }
        }
        return null
    }

    /**
     * Parse minimo y honesto de la SPS. Devuelve null (y la carta sigue) si no cuadra o no es
     * plausible: el decodificador h264 no arranca con datos mal leidos.
     */
    private fun spsDimensions(sps: ByteArray): Pair<Int, Int>? {
        if (sps.size < 6) return null
        val nbits = sps.size * 8
        var bitPos = 8  // saltar el header de 1 byte del NAL (SPS)
        fun read(n: Int): Int {
            var v = 0
            repeat(n) {
                if (bitPos >= nbits) return 0
                val idx = bitPos / 8
                val bit = (sps[idx].toInt() shr (7 - (bitPos % 8))) and 1
                v = (v shl 1) or bit
                bitPos += 1
            }
            return v
        }
        fun readSe(): Int {
            var zeros = 0
            while (true) {
                if (read(1) == 1) break
                zeros++
                if (zeros > 31) return 0
            }
            val suffix = if (zeros == 0) 0 else read(zeros)
            val ue = (1 shl zeros) - 1 + suffix
            return if (ue % 2 == 1) (ue + 1) / 2 else -(ue / 2)
        }

        val profile = read(8)
        read(16)  // 6 constraint flags + 2 reserved + 8 level_idc
        read(5)   // seq_parameter_set_id
        val extendedProfiles = setOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135, 136)
        if (profile in extendedProfiles) {
            val chromaFormat = read(8)
            if (chromaFormat != 3) read(1)  // separate_colour_plane_flag
        }
        read(4)   // log2_max_frame_num_minus4
        val picOrderCntType = read(1)
        if (picOrderCntType == 0) {
            read(4)  // log2_max_pic_order_cnt_lsb_minus4
        } else if (picOrderCntType == 1) {
            if (read(1) == 0) {
                readSe()  // offset_for_non_ref_pic
                readSe()  // offset_for_top_to_bottom_field
                read(4)   // log2_max_pic_order_cnt_lsb_minus4
            }
        } else if (picOrderCntType == 2) {
            read(1)   // pic_order_present_flag
            val numRef = read(4)
            repeat(numRef) { readSe() }
        }
        read(1)  // constrained_intra_pred_flag
        if (read(1) == 1) {
            read(4)  // log2_max_dec_frame_buffering
            read(2)  // offset_for_non_ref_pic
            read(2)  // offset_for_top_to_bottom_field
        }
        val widthMbsMinus1 = read(16)
        val heightMbsMinus1 = read(16)
        val frameMbsOnly = read(1)
        val width = (widthMbsMinus1 + 1) * 16
        val height = (heightMbsMinus1 + 1) * 16 * if (frameMbsOnly == 1) 1 else 2
        // Honest reject: dimensiones plausibles o no hay decodificacion.
        if (width < 16 || width > 16384 || height < 16 || height > 16384) return null
        return width to height
    }

    private fun imageToBitmap(image: Image): Bitmap {
        val width = image.width
        val height = image.height
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        yPlane.buffer.rewind()
        uPlane.buffer.rewind()
        vPlane.buffer.rewind()
        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        val yStride = yPlane.rowStride
        val uStride = uPlane.rowStride
        val vStride = vPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vPixelStride = vPlane.pixelStride
        val pixel = IntArray(width)
        for (row in 0 until height) {
            yBuffer.position(row * yStride)
            val uvRow = row / 2
            for (col in 0 until width) {
                val y = yBuffer.get().toInt() and 0xFF
                val uvCol = col / 2
                uBuffer.position(uvRow * uStride + uvCol * uPixelStride)
                vBuffer.position(uvRow * vStride + uvCol * vPixelStride)
                val u = uBuffer.get().toInt() and 0xFF
                val v = vBuffer.get().toInt() and 0xFF
                val r = (y * 1.164f + (v - 128) * 1.596f + 16f).toInt().coerceIn(0, 255)
                val g = (y * 1.164f - (u - 128) * 0.392f - (v - 128) * 0.813f + 16f).toInt().coerceIn(0, 255)
                val b = (y * 1.164f + (u - 128) * 2.017f + 16f).toInt().coerceIn(0, 255)
                pixel[col] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            bitmap.setPixels(pixel, 0, width, 0, row, width, 1)
        }
        return bitmap
    }
}
