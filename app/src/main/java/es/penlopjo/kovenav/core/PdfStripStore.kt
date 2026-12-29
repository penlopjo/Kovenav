package es.penlopjo.kovenav.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * T4.2, lote 5: el store del roadbook en PDF (Rodibook 2021 Pro y otros: una página con la tira
 * de imagen y sin capa de texto). Guarda los bytes en `filesDir`, abre la página con el
 * [PdfRenderer] del sistema (sin librerías nuevas) y pinta rebanadas de la tira bajo demanda.
 *
 * La mesa es un único Flow ([strip] + [offsetPt]): el panel del móvil y la hoja de la TFT pintan
 * lo mismo (norma dura 3). La línea de log la dice la puerta, no el store (norma dura 5), salvo
 * el vaciado, que se confirma aquí igual que en [RoadbookStore.clear].
 */
object PdfStripStore {
    private const val FILE = "kovenav-roadbook.pdf"

    /** La página de la tira, en puntos: ancho y alto. */
    data class Strip(val widthPt: Float, val heightPt: Float)

    private val _strip = MutableStateFlow<Strip?>(null)
    val strip: StateFlow<Strip?> = _strip

    /** Desplazamiento de la ventana sobre la tira, en puntos de página (lo mueven el dedo y el
     *  mando con [shift]). */
    private val _offsetPt = MutableStateFlow(0f)
    val offsetPt: StateFlow<Float> = _offsetPt

    private var renderer: PdfRenderer? = null
    private var page: PdfRenderer.Page? = null

    /** Recupera el PDF guardado al arrancar; un fichero que ya no abre se ignora. */
    fun init(context: Context) {
        val f = File(context.filesDir, FILE)
        if (!f.exists()) return
        open(f)
    }

    /** Escribe los bytes, abre la página y publica la tira; null si el PDF no abre: la puerta
     *  dice la línea y no se toca lo que había. */
    fun load(context: Context, bytes: ByteArray): Strip? {
        val f = File(context.filesDir, FILE)
        val wrote = runCatching { f.writeBytes(bytes) }.isSuccess
        if (!wrote) return null
        return open(f)
    }

    /** Vacía la tira en PDF: cierra la página, borra el fichero y la mesa. */
    fun clear(context: Context) {
        closePage()
        runCatching { File(context.filesDir, FILE).delete() }
        _strip.value = null
        _offsetPt.value = 0f
        KoveLog.add("roadbook", "la tira en PDF se vacía")
    }

    /** Altura de ventana en puntos de la última rebanada pintada: es la que sabe dónde acaba la
     *  tira para [shift]; antes de pintar nada no se desplaza. */
    private var lastWinPt = 0f

    /** El `▲`/`▼` de la hoja en PDF: desplaza la ventana en puntos de página, recortado a la
     *  tira con la altura de ventana de la última rebanada ([lastWinPt]). */
    fun shift(deltaPt: Float) {
        val s = _strip.value ?: return
        val win = lastWinPt.coerceAtLeast(1f)
        _offsetPt.value = PdfStrip.step(_offsetPt.value, deltaPt, s.heightPt, win)
    }

    /** Vuelve a cero el desplazamiento: cargar o vaciar la tira vuelve al principio. */
    private fun resetOffset() {
        _offsetPt.value = 0f
    }

    /** Pinta la rebanada visible en un bitmap de `widthPx` de ancho; null si no hay tira o el
     *  render falla (la hoja cae a su fondo). Sincronizado: [PdfRenderer.Page] no lo es. */
    @Synchronized
    fun render(widthPx: Int, winPx: Int): Bitmap? {
        val pg = page ?: return null
        val s = _strip.value ?: return null
        val scale = widthPx.toFloat() / s.widthPt
        if (scale <= 0f) return null
        val winPt = winPx.toFloat() / scale
        lastWinPt = winPt
        val slice = PdfStrip.slice(s.heightPt, winPt, _offsetPt.value) ?: return null
        val hPx = Math.round(slice.heightPt * scale).coerceAtLeast(1)
        return runCatching {
            val bmp = Bitmap.createBitmap(widthPx, hPx, Bitmap.Config.ARGB_8888)
            // El recorte de `Page.render` es un `Rect` entero en puntos de página.
            pg.render(
                bmp,
                android.graphics.Rect(
                    0,
                    slice.topPt.toInt(),
                    s.widthPt.toInt(),
                    (slice.topPt + slice.heightPt).toInt(),
                ),
                null,
                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
            )
            bmp
        }.getOrNull()
    }

    private fun open(f: File): Strip? {
        closePage()
        val out = runCatching {
            val r = PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY))
            if (r.pageCount < 1) {
                r.close()
                return@runCatching null
            }
            val pg = r.openPage(0)
            renderer = r
            page = pg
            Strip(pg.width.toFloat(), pg.height.toFloat())
        }.getOrNull()
        if (out == null) return null
        _strip.value = out
        resetOffset()
        return out
    }

    private fun closePage() {
        runCatching { page?.close() }
        runCatching { renderer?.close() }
        page = null
        renderer = null
    }
}