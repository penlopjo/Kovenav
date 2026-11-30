package es.penlopjo.kovenav.mirror

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.SystemClock
import android.view.Surface
import es.penlopjo.kovenav.core.KoveLog
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The frame writer the app owns.
 *
 * The field measurement killed the old pipeline: `lockCanvas` on the encoder input surface returns
 * `null` (the compositor owns it), and a virtual display is painted by the system **only while the
 * phone screen is on** — so with the phone in the pocket, the black screen paints the black display,
 * the encoder repeats that frame, and the bike stays black while the app, the service and the TCP
 * link are all alive.
 *
 * EGL + GLES2 on the encoder's input surface is the shape MudNav-style apps use: **the app draws the
 * frame and hands it to the encoder**. No display, no screen, no compositor. What the app draws is
 * what the head unit decodes, and the phone can be asleep.
 *
 * The thread owns the EGL context, so the paint, the upload and the swap happen in one place. A
 * texture from the [Bitmap] is the whole frame; a screen off means the app keeps painting.
 */
class GlFrameWriter(
    private val surface: Surface,
    private val width: Int,
    private val height: Int,
) {
    private var display = EGL14.EGL_NO_DISPLAY
    private var context = EGL14.EGL_NO_CONTEXT
    private var eglSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var texture = 0
    private var vertexBuf = ByteBuffer.allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var texBuf = ByteBuffer.allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    /** The frame the app painted, in the encoder, in ms of the last paint. */
    @Volatile var lastPaintMs = 0L
        private set
    /** The two halves of a paint, measured apart: the bitmap upload and the buffer swap. The field read
     *  `último pintado` as one number and could not tell a slow upload from a slow swap. */
    @Volatile var uploadMs = 0L
        private set
    @Volatile var swapMs = 0L
        private set
    @Volatile var framesPainted = 0
        private set
    @Volatile var lastError = ""
        private set

    /** The attribute locations are read once after the link, not once per frame. */
    private var aPos = 0
    private var aTex = 0

    init {
        // A fullscreen quad: the frame is the whole texture, so the vertex data is fixed.
        vertexBuf.put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).position(0)
        texBuf.put(floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f)).position(0)
    }

    /** EGL + shader setup. Everything is guarded: a failed GL session is reported, not thrown. */
    fun init() {
        runCatching {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val major = IntArray(1)
            val minor = IntArray(1)
            check(EGL14.eglInitialize(display, major, 0, minor, 0)) { "eglInitialize falló" }
            val cfgs = arrayOf<EGLConfig?>(null)
            val nCfg = IntArray(1)
            check(
                EGL14.eglChooseConfig(
                    display,
                    intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                        EGL14.EGL_RENDERABLE_TYPE, 4 /* EGL_OPENGL_ES2_BIT */,
                        // The MediaCodec input surface is **opaque** (no alpha) and must be recordable:
                        // with ALPHA_SIZE 8 and no recording bit, `eglCreateWindowSurface` refuses the
                        // encoder surface — the measured failure `eglCreateWindowSurface falló`. This is
                        // the config the Grafika texture-encoder sample uses, with the Android recordable
                        // bit. The public SDK exposes it as `EGLExt.EGL_RECORDABLE_ANDROID` (0x3142),
                        // the config attribute the Grafika texture-encoder sample uses.
                        EGLExt.EGL_RECORDABLE_ANDROID, 1,
                        EGL14.EGL_NONE),
                    0, cfgs, 0, 1, nCfg, 0
                ) && nCfg[0] > 0 && cfgs[0] != null
            ) { "eglChooseConfig no dio config GL ES 2" }
            val cfg = cfgs[0]!!
            context = EGL14.eglCreateContext(display, cfg, EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext falló" }
            // The encoder surface already has its geometry (the MediaFormat width/height), so the
            // window surface is created **without** the WIDTH/HEIGHT attribs: with them the producer
            // surface refuses the EGL window (`eglCreateWindowSurface falló`, measured on the bench).
            // This is the Grafika `EglCore.createWindowSurface(Object)` call shape.
            eglSurface = EGL14.eglCreateWindowSurface(display, cfg, surface,
                intArrayOf(EGL14.EGL_NONE), 0)
            check(eglSurface != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface falló" }
            check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) { "eglMakeCurrent falló" }
            program = buildProgram()
            check(program != 0) { "el shader no se compiló" }
            aPos = GLES20.glGetAttribLocation(program, "aPos")
            aTex = GLES20.glGetAttribLocation(program, "aTex")
            val tex = IntArray(1)
            GLES20.glGenTextures(1, tex, 0)
            texture = tex[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            lastError = ""
        }.onFailure { e ->
            lastError = "la superficie GL del encoder no se pudo abrir: ${e.message}"
            KoveLog.add("TFT", "$lastError · la app no puede escribir sus frames")
        }
    }

    /** Paint one frame the app composed: upload the bitmap, draw the quad, swap. */
    fun paint(bitmap: Bitmap) {
        if (eglSurface == EGL14.EGL_NO_SURFACE) return
        val t0 = SystemClock.elapsedRealtime()
        runCatching {
            check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) {
                "eglMakeCurrent falló: 0x${EGL14.eglGetError().toString(16)}"
            }
            GLES20.glViewport(0, 0, width, height)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            val t1 = SystemClock.elapsedRealtime()
            tftTrace("KoveNav TFT GL upload") { GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0) }
            uploadMs = SystemClock.elapsedRealtime() - t1
            GLES20.glUseProgram(program)
            vertexBuf.position(0); texBuf.position(0)
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, vertexBuf)
            GLES20.glEnableVertexAttribArray(aTex)
            GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, texBuf)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(aPos)
            GLES20.glDisableVertexAttribArray(aTex)
            val t2 = SystemClock.elapsedRealtime()
            tftTrace("KoveNav TFT GL swap") {
                check(EGL14.eglSwapBuffers(display, eglSurface)) {
                    "eglSwapBuffers falló: 0x${EGL14.eglGetError().toString(16)}"
                }
            }
            swapMs = SystemClock.elapsedRealtime() - t2
            framesPainted += 1
            lastPaintMs = SystemClock.elapsedRealtime() - t0
            if (lastError.isNotEmpty()) KoveLog.add("TFT", "el pintado GL se ha recuperado")
            lastError = ""
        }.onFailure { e ->
            val error = "la app no pudo pintar el frame GL: ${e.message}"
            if (lastError != error) KoveLog.add("TFT", error)
            lastError = error
        }
    }

    /** The keyframe is asked on the encoder (`PARAMETER_KEY_REQUEST_SYNC_FRAME`), not on GL: the public
     *  API exposes no `glMarkBuffer`, and the encoder owns the stream. */

    fun release() {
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
    }

    /** The status line the field log reads: what the app painted, and what GL answered. */
    fun statusLine(): String =
        "frames GL ${framesPainted} · último pintado ${lastPaintMs} ms (subida ${uploadMs} · swap ${swapMs}) · " +
            (if (lastError.isEmpty()) "gl ok" else lastError)

    private fun buildProgram(): Int {
        val vs = """
            attribute vec2 aPos;
            attribute vec2 aTex;
            varying vec2 vTex;
            void main() { vTex = aTex; gl_Position = vec4(aPos, 0.0, 1.0); }
        """
        val fs = """
            precision mediump float;
            varying vec2 vTex;
            uniform sampler2D uTex;
            void main() { gl_FragColor = texture2D(uTex, vTex); }
        """
        fun compile(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                KoveLog.add("TFT", "shader GL rechazado: ${GLES20.glGetShaderInfoLog(s)}")
                GLES20.glDeleteShader(s)
                return 0
            }
            return s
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
            KoveLog.add("TFT", "programa GL no enlazó: ${GLES20.glGetProgramInfoLog(p)}")
            return 0
        }
        return p
    }
}
