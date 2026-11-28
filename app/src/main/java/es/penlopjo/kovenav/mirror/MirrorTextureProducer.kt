package es.penlopjo.kovenav.mirror

import android.graphics.SurfaceTexture
import android.hardware.display.VirtualDisplay
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MirrorFrame
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * El productor de textura del **espejo**: la superficie que el sistema vuelca en la display virtual del
 * `AUTO_MIRROR`, y el `glViewport` que la encaja en la superficie del encoder.
 *
 * Lo que midió la tanda del 2026-11-28 (`tmp/field/2026-11-28-ajustes-camino-tft`): con la pantalla
 * encendida la proyección **llega bien**, y el rider la describe como «siempre es una pantalla
 * recortada». La causa es la mesa, y el productor es su consumidor: la display se crea con el **aspect del
 * teléfono** (`MirrorFrame.displayOf`, 600x1333 en el Xiaomi 1080x2400), no con el de la panel
 * (600x1024, relación 0,586). `MirrorFrame.encajeOf` conserva la imagen entera: con bandas en `encaja`
 * o deformada para llenar la franja visible en `estira`. El productor lee el modo en el hilo GL y
 * escribe la línea cuando cambia el viewport (norma dura 5).
 *
 * **Una superficie, una llave** (norma dura 2): en el espejo la superficie es la pantalla de la app que el
 * rider abre, así que este productor no pinta anillo ni cartas: sólo copia y encaja. La mesa del camino
 * (`MirrorPathGate`) dice que el anillo se pinta sólo en el pintado.
 *
 * doc: `docs/tft-feed.md`.
 */
class MirrorTextureProducer(
    private val encoderSurface: Surface,
    /** La superficie del encoder, la panel de la Kove (600x1024), la que el códec codifica. */
    private val panelW: Int,
    private val panelH: Int,
    /** La display virtual: el aspect del teléfono, la que el sistema espeja. */
    displayW: Int,
    displayH: Int,
) {
    @Volatile private var captureSize = displayW to displayH
    private var glThread: HandlerThread? = null
    private var glHandler: Handler? = null
    private var display = EGL14.EGL_NO_DISPLAY
    private var context = EGL14.EGL_NO_CONTEXT
    private var eglSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var texture = 0
    private var st: SurfaceTexture? = null

    /** La superficie que se entrega a `createVirtualDisplay`: el sistema espeja la pantalla del teléfono
     *  dentro de esta superficie, y el productor la lee como textura OES. */
    var vdSurface: Surface? = null
        private set

    private var aPos = 0
    private var aTex = 0
    private var uST = 0
    private var uTex = 0
    private val stMatrix = FloatArray(16)
    private var lastTextureTransform = ""
    private val vertexBuf: java.nio.FloatBuffer =
        ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val texBuf: java.nio.FloatBuffer =
        ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    /** Los contadores que el log de campo lee: cuadros espejados y el coste del último. */
    @Volatile var framesMirrored = 0
        private set
    @Volatile var lastFrameMs = 0L
        private set
    @Volatile var lastEncaje = ""
        private set
    @Volatile var lastError = ""
        private set
    /** El peor swap que ya se escribió en el log: la línea de la puerta se escribe una sola vez por salto. */
    @Volatile private var stallLogged = 0L

    init {
        // El quad de la pantalla entera.
        vertexBuf.put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).position(0)
    }

    /** EGL + shader OES + `SurfaceTexture`, en el hilo GL. Devuelve false si la sesión GL no se abrió:
     *  la línea lo dice y el espejo no arranca, sin lanzar la excepción al servicio. */
    fun init(): Boolean {
        val thread = HandlerThread("kove-mirror-gl").apply { start() }
        glThread = thread
        val handler = Handler(thread.looper)
        glHandler = handler
        val latch = java.util.concurrent.CountDownLatch(1)
        var ok = false
        handler.post {
            try {
                initEgl()
                initGl()
                initSurfaceTexture()
                ok = true
            } catch (e: Exception) {
                lastError = "la sesión GL del espejo no se abrió: ${e.javaClass.simpleName}: ${e.message}"
            } finally {
                latch.countDown()
            }
        }
        latch.await(4, java.util.concurrent.TimeUnit.SECONDS)
        if (lastError.isNotEmpty()) KoveLog.add("espejo", "$lastError · la display del espejo no tiene productor")
        return ok && lastError.isEmpty()
    }

    private fun initEgl() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "eglGetDisplay falló" }
        val major = IntArray(1)
        val minor = IntArray(1)
        check(EGL14.eglInitialize(display, major, 0, minor, 0)) { "eglInitialize falló" }
        val cfgs = arrayOf<EGLConfig?>(null)
        val nCfg = IntArray(1)
        // La misma config que el escritor de frames del pintado: la superficie del encoder es **opaca** y
        // tiene que ser recordable, y con ALPHA_SIZE 8 sin el bit de grabación `eglCreateWindowSurface` la
        // rechaza (el `eglCreateWindowSurface falló` medido en la mesa).
        check(
            EGL14.eglChooseConfig(
                display,
                intArrayOf(
                    EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, 4 /* EGL_OPENGL_ES2_BIT */,
                    EGLExt.EGL_RECORDABLE_ANDROID, 1,
                    EGL14.EGL_NONE,
                ),
                0, cfgs, 0, 1, nCfg, 0,
            ) && nCfg[0] > 0 && cfgs[0] != null
        ) { "eglChooseConfig no dio config GL ES 2 recordable" }
        val cfg = cfgs[0]!!
        context = EGL14.eglCreateContext(
            display, cfg, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        )
        check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext falló" }
        // La superficie del encoder ya trae su geometría (el width/height del MediaFormat), así que el
        // window surface se crea **sin** los attributos WIDTH/HEIGHT (la medción de la mesa).
        eglSurface = EGL14.eglCreateWindowSurface(display, cfg, encoderSurface, intArrayOf(EGL14.EGL_NONE), 0)
        check(eglSurface != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface falló" }
        check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) { "eglMakeCurrent falló" }
    }

    private fun initGl() {
        program = buildProgram()
        check(program != 0) { "el shader OES no se compiló" }
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aTex = GLES20.glGetAttribLocation(program, "aTex")
        uST = GLES20.glGetUniformLocation(program, "uSTMatrix")
        uTex = GLES20.glGetUniformLocation(program, "sTex")
        val tex = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        texture = tex[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    /** Los cuadros que **el sistema** puso en la superficie, contados en el listener. Con `framesMirrored`
     *  forman el congelador: si la display manda cuadros y el productor no pinta, el bucle está bloqueado en
     *  el swap; si la display no manda (pantalla quieta), el productor no pinta y eso es reposo, no fallo. */
    @Volatile var framesAvailable = 0
        private set

    /** La bandera de cuadro pendiente: el listener del sistema **sólo** la pone, nunca pinta. Si el listener
     *  pintaba, un `eglSwapBuffers` bloqueado (la cola de entrada del códec llena) cerraba el looper y el
     *  productor se quedaba congelado: la mesa midió `cuadros 1527` sin moverse mientras la pantalla cambiaba.
     *  Con la bandera, el bucle de cadencia es el único que entra en GL, y el looper siempre vuelve. */
    private val pending = java.util.concurrent.atomic.AtomicBoolean(false)
    private var lastFit: Pair<String, MirrorFrame.Margins>? = null
    private var lastPresentationNs = 0L

    /** La cadencia del pintado del espejo: el mismo ritmo que el códec ([MirrorService.TFT_FPS]), para que
     *  el productor no le meta cuadros más rápido de lo que el códec los consume. */
    private val cadenceMs = 1000L / 30

    private val tick = object : Runnable {
        override fun run() {
            val s = st ?: return
            val newFrame = pending.compareAndSet(true, false)
            val fit = KoveState.mirrorMode.value to KoveState.mirrorMargins.value
            if (MirrorFrame.needsRedraw(newFrame, framesMirrored > 0, fit != lastFit)) {
                drawFrame(s, newFrame, fit)
            }
            glHandler?.postDelayed(this, cadenceMs)
        }
    }

    private fun initSurfaceTexture() {
        val s = SurfaceTexture(texture)
        // La superficie del espejo es la display, no la panel: su tamaño es el aspect del teléfono, y el
        // encaje a la panel lo pone el viewport.
        val (width, height) = captureSize
        s.setDefaultBufferSize(width, height)
        val h = glHandler!!
        s.setOnFrameAvailableListener({ _ ->
            framesAvailable += 1
            pending.set(true)
        }, h)
        st = s
        vdSurface = Surface(s)
        h.post(tick)
    }

    /** Update the buffer and its virtual display on the same thread that draws the texture. */
    fun resizeCapture(width: Int, height: Int, virtualDisplay: VirtualDisplay, dpi: Int) {
        val h = glHandler
        if (h == null || !h.post {
            val surfaceTexture = st
            if (surfaceTexture == null) {
                KoveLog.add("espejo", "no se pudo cambiar la captura: textura cerrada")
            } else if (captureSize != (width to height)) {
                val oldSize = captureSize
                try {
                    surfaceTexture.setDefaultBufferSize(width, height)
                    virtualDisplay.resize(width, height, dpi)
                    captureSize = width to height
                    KoveLog.add("espejo", "display de captura cambiada a ${width}x$height")
                } catch (e: RuntimeException) {
                    KoveLog.add("espejo", "no se pudo cambiar la captura: ${e.javaClass.simpleName}: ${e.message}")
                    try {
                        surfaceTexture.setDefaultBufferSize(oldSize.first, oldSize.second)
                    } catch (restore: RuntimeException) {
                        KoveLog.add("espejo", "no se pudo restaurar la textura: ${restore.javaClass.simpleName}: ${restore.message}")
                    }
                }
            }
        }) {
            KoveLog.add("espejo", "no se pudo cambiar la captura: hilo GL cerrado")
        }
    }

    /** Un cuadro espejado: la textura del sistema, encajada en la panel por el viewport de la mesa. */
    private fun drawFrame(s: SurfaceTexture, newFrame: Boolean, fit: Pair<String, MirrorFrame.Margins>) {
        if (eglSurface == EGL14.EGL_NO_SURFACE) return
        val t0 = SystemClock.elapsedRealtime()
        try {
            EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)
            if (newFrame) {
                s.updateTexImage()
                s.getTransformMatrix(stMatrix)
            }
            val transformLine =
                "matriz de textura ${stMatrix[0]},${stMatrix[4]},${stMatrix[12]} / " +
                    "${stMatrix[1]},${stMatrix[5]},${stMatrix[13]} · matriz de Android"
            if (transformLine != lastTextureTransform) {
                lastTextureTransform = transformLine
                KoveLog.add("espejo", transformLine)
            }
            val (mode, margins) = fit
            val (displayW, displayH) = captureSize
            val e = MirrorFrame.encajeOf(mode, displayW, displayH, margins)
            val line = e.line(mode, displayW, displayH) +
                " · cabecera ${margins.top} px · pie ${margins.bottom} px"
            if (line != lastEncaje) {
                lastEncaje = line
                KoveLog.add("espejo", line)
            }
            // 1. La panel entera se limpia a negro: las bandas que la mesa no usa son negro, no basura del
            //    cuadro anterior.
            GLES20.glViewport(0, 0, panelW, panelH)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            // 2. El viewport es el rectángulo de la mesa (`y` desde abajo, GL).
            GLES20.glViewport(e.x, e.y, e.w, e.h)
            // 3. La textura entra entera en ambos modos.
            texBuf.position(0)
            texBuf.put(floatArrayOf(e.u0, e.v0, e.u1, e.v0, e.u0, e.v1, e.u1, e.v1))
            texBuf.position(0)
            GLES20.glUseProgram(program)
            vertexBuf.position(0)
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, vertexBuf)
            GLES20.glEnableVertexAttribArray(aTex)
            GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, texBuf)
            GLES20.glUniformMatrix4fv(uST, 1, false, stMatrix, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
            GLES20.glUniform1i(uTex, 0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(aPos)
            GLES20.glDisableVertexAttribArray(aTex)
            // La marca de tiempo de la display: con `eglPresentationTimeANDROID` el códec pone el cuadro en
            // el tiempo del sistema, y el stream no se descoloca cuando el teléfono manda cuadros rápido.
            val timestamp = maxOf(lastPresentationNs + 1, if (newFrame) s.timestamp else System.nanoTime())
            EGLExt.eglPresentationTimeANDROID(display, eglSurface, timestamp)
            check(EGL14.eglSwapBuffers(display, eglSurface)) { "eglSwapBuffers falló" }
            lastPresentationNs = timestamp
            lastFit = fit
            framesMirrored += 1
            lastFrameMs = SystemClock.elapsedRealtime() - t0
            lastError = ""
            // El swap bloqueado es la señal de que la display manda más rápido que el códec: se escribe una
            // vez, no en cada cuadro, y la cadencia ya lo corta (norma dura 5, la puerta se ve en el log).
            if (lastFrameMs > cadenceMs * 4 && lastFrameMs > stallLogged) {
                stallLogged = lastFrameMs
                KoveLog.add(
                    "espejo",
                    "el swap del espejo tardó $lastFrameMs ms · la display manda más rápido que el códec · " +
                        "el productor paga la cadencia de $cadenceMs ms",
                )
            }
        } catch (e: Exception) {
            val error = "el productor del espejo no pudo pintar el cuadro: ${e.javaClass.simpleName}: ${e.message}"
            if (lastError != error) KoveLog.add("espejo", error)
            lastError = error
        }
    }

    /** La línea que el log de campo lee: cuadros espejados, el último encaje y su coste. */
    fun statusLine(): String {
        val (displayW, displayH) = captureSize
        return "productor de textura OES ${displayW}x$displayH · display encajada a ${panelW}x$panelH · " +
            "cuadros $framesMirrored de $framesAvailable mandados · último $lastFrameMs ms · $lastEncaje · " +
            (if (lastError.isEmpty()) "gl ok" else lastError)
    }

    fun release() {
        val h = glHandler ?: return
        val latch = java.util.concurrent.CountDownLatch(1)
        h.post {
            runCatching { st?.setOnFrameAvailableListener(null) }
            runCatching { st?.release() }
            runCatching { vdSurface?.release() }
            runCatching { if (program != 0) GLES20.glDeleteProgram(program) }
            runCatching { if (texture != 0) GLES20.glDeleteTextures(1, intArrayOf(texture), 0) }
            if (display != EGL14.EGL_NO_DISPLAY) {
                runCatching { EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT) }
                runCatching { if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface) }
                runCatching { if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context) }
                runCatching { EGL14.eglReleaseThread() }
                runCatching { EGL14.eglTerminate(display) }
            }
            display = EGL14.EGL_NO_DISPLAY
            context = EGL14.EGL_NO_CONTEXT
            eglSurface = EGL14.EGL_NO_SURFACE
            program = 0
            texture = 0
            st = null
            vdSurface = null
            latch.countDown()
        }
        latch.await(2, java.util.concurrent.TimeUnit.SECONDS)
        glThread?.quitSafely()
        glThread = null
        glHandler = null
    }

    private fun buildProgram(): Int {
        val vs = """
            attribute vec2 aPos;
            attribute vec2 aTex;
            varying vec2 vTex;
            uniform mat4 uSTMatrix;
            void main() { vTex = (uSTMatrix * vec4(aTex, 0.0, 1.0)).xy; gl_Position = vec4(aPos, 0.0, 1.0); }
        """
        val fs = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTex;
            uniform samplerExternalOES sTex;
            void main() { gl_FragColor = texture2D(sTex, vTex); }
        """
        fun compile(type: Int, src: String): Int {
            val sh = GLES20.glCreateShader(type)
            GLES20.glShaderSource(sh, src)
            GLES20.glCompileShader(sh)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(sh, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                KoveLog.add("espejo", "shader OES rechazado: ${GLES20.glGetShaderInfoLog(sh)}")
                GLES20.glDeleteShader(sh)
                return 0
            }
            return sh
        }
        val v = compile(GLES20.GL_VERTEX_SHADER, vs)
        val f = compile(GLES20.GL_FRAGMENT_SHADER, fs)
        if (v == 0 || f == 0) return 0
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, v)
        GLES20.glAttachShader(p, f)
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            KoveLog.add("espejo", "programa OES no enlazó: ${GLES20.glGetProgramInfoLog(p)}")
            return 0
        }
        return p
    }
}
