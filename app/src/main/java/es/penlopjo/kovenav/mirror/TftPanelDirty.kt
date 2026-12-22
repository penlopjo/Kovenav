package es.penlopjo.kovenav.mirror

import android.graphics.Rect
import android.os.SystemClock
import android.view.ViewParent
import es.penlopjo.kovenav.core.KoveLog

/**
 * **Los rect sucios del lienzo de la Kove, con el nombre de quien los trajo.** Sale de
 * `TftPanelOverlay.kt` por la regla dura 9 de AGENTS.md: la contabilidad de lo que paga cada frame es una
 * sola responsabilidad, y el banco (`tools/bench.ps1`, `tools/fps.ps1`) la lee línea a línea. La overlay es
 * el `ViewGroup` que Android invalida, así que las tres puertas (`invalidate`, `invalidateChildInParent`,
 * `invalidate(l,t,r,b)`) son `super` de la vista y se pasan como funciones: la contabilidad vive aquí, y la
 * vista sólo llama.
 *
 * **La regla que se conserva:** una invalidación entera sólo se paga si una **puerta** la pidió.
 * `ViewRootImpl` invalida la raíz tras cada trazado (limpia su estado de dibujado), y eso **no** es un
 * cambio de contenido: los 1001 frames de `tmp/bench/2026-11-27-bank18/` pagaron `clip 600x1024 quien raiz`
 * a 1 Hz sin que el rider viera nada nuevo. Un `invalidate()` sin puerta no marca rect.
 */
internal class TftDirtyMarks(
    private val boxW: () -> Int,
    private val boxH: () -> Int,
    private val scrollX: () -> Int,
    private val scrollY: () -> Int,
    /** La sección cuyo contenedor contiene el centro del rect (`PanelRing.sectionAt`), o `null`. */
    private val sectionAt: (Int, Int) -> String?,
    private val superInvalidate: () -> Unit,
    private val superInvalidateBox: (Int, Int, Int, Int) -> Unit,
    private val superChild: (IntArray, Rect) -> ViewParent?,
) {
    /** The paint mode draws the tree into a cached layer, and the layer is repainted **only** when the
     *  tree asked to be drawn: a child invalidation (the ring focus, a chip row, a card opening) goes
     *  through `invalidateChild`, and the root's own repaint through `invalidate`. A frame that changes
     *  nothing in the panel then costs a bitmap blit, not a layout plus a draw of the whole tree.
     *  The frame source takes the flag once per frame. */
    @Volatile var panelDirty = true

    /** **La puerta que invalidó el lienzo entero.** Una invalidación de la root cubre toda la panel, y el
     *  `draw` paga los 600x1024. La línea de costes nombra la última puerta que lo hizo
     *  (`full anillo`), porque una puerta sin línea no se puede medir en campo (norma dura 5). */
    @Volatile private var lastFullTag = ""
    @Volatile private var fullPending = false
    private var lastDoorLogAt = 0L
    /** La puerta que pidió la invalidación entera, y que el `invalidate()` del sistema debe consumir. */
    @Volatile private var pendingDoor: String? = null

    /** **Un rect sucio con el nombre de quien lo trajo.** La etiqueta vive dentro del rect, y la frame toma
     *  los dos juntos: la lista de rects y el nombre del rect más grande. Por separado, el `quien` se
     *  perdía (381 de 440 frames sin nombre, `tmp/bench/2026-11-27-bank15/`). */
    private class MarkedRect(val r: Rect, val tag: String)
    private val marks = ArrayList<MarkedRect>()

    /** **La puerta de un rect.** La misma línea de diagnóstico que la puerta entera, pero el área pagada es
     *  el rect: la sección que ganó o perdió una clave repinta su rect, no los 600x1024. */
    fun invalidateTaggedRect(tag: String, rect: IntArray) {
        lastFullTag = tag
        panelDirty = true
        marks.add(MarkedRect(Rect(rect[0], rect[1], rect[2], rect[3]), tag))
        superInvalidateBox(rect[0], rect[1], rect[2], rect[3])
    }

    fun takeFullTag(): String = lastFullTag

    /** **La puerta consumida.** La frame pregunta una vez por latido: si una puerta pidió la invalidación
     *  entera en este latido, el `draw` paga el lienzo; si no, paga el rect de las secciones que cambió. El
     *  nombre se queda para la línea (`full gate`), y la puerta se consume aquí para que no la pague el
     *  latido siguiente. */
    fun takeFullDoor(): Boolean {
        val door = fullPending
        fullPending = false
        return door
    }

    /** **La puerta nombrada.** Una invalidación entera sólo se paga si una puerta la pidió: la `gate` de
     *  `TftRemoteUi`, el foco, el modo, el anillo que gana claves. La marca `raiz` lleva el nombre de la
     *  puerta, y la frame lo escribe (`full gate`). */
    fun invalidateTagged(tag: String) {
        lastFullTag = tag
        pendingDoor = tag
        fullPending = true
        panelDirty = true
        marks.add(MarkedRect(Rect(0, 0, boxW(), boxH()), "raiz"))
        // **La puerta se oye.** Una puerta que paga el lienzo entero sin línea no se puede medir en campo
        // (norma dura 5), y el banco la contaba por etiquetas repetidas. Dedupe de 1 s por puerta: el banco
        // lee la rafa, no el ruido de cada frame.
        val now = SystemClock.elapsedRealtime()
        if (now - lastDoorLogAt > 1000L) {
            lastDoorLogAt = now
            KoveLog.add("pintado", "puerta $tag · la capa paga el lienzo entero 600x1024")
        }
        superInvalidate()
    }

    /** **La invalidación entera de la raíz sólo la marcan las puertas.** La puerta pendiente se consume, y
     *  sin puerta no hay rect: la capa se queda como está, y el frame blit la bitmap sin repintar el árbol. */
    fun invalidate() {
        val door = pendingDoor
        pendingDoor = null
        panelDirty = true
        if (door != null) marks.add(MarkedRect(Rect(0, 0, boxW(), boxH()), "raiz"))
        superInvalidate()
    }

    /** La puerta estándar de Android: `invalidateChild` sube el rect sucio por el árbol y cada padre
     *  recibe la posición del hijo en su espacio (`location`) y el rect en el espacio del hijo (`dirty`).
     *  El rect se pasa al espacio de la overlay (offset de la posición, menos el scroll) y se recorta al
     *  lienzo. Un rect vacío no ensucia la capa. */
    fun invalidateChildInParent(location: IntArray, dirty: Rect): ViewParent? {
        val r = Rect(dirty)
        r.offset(location[0] - scrollX(), location[1] - scrollY())
        // **El rect se recorta o no existe.** `intersect` devuelve `false` y deja el rect
        // original intacto si no hay intersección, así que el resultado manda: sin intersección
        // no hay rect que ensuciar (el comment de arriba lo prometía y el bug lo rompía).
        if (r.intersect(0, 0, boxW(), boxH()) && !r.isEmpty) {
            panelDirty = true
            // **Quién trae el rect.** `invalidateChild` es final en ViewGroup, así que el hijo se identifica
            // por el rect subido al lienzo: la sección cuyo contenedor contiene el centro del rect
            // ([PanelRing.sectionAt]), o `hijo` si el centro no cae en ninguna sección.
            marks.add(
                MarkedRect(
                    Rect(r),
                    sectionAt((r.left + r.right) / 2, (r.top + r.bottom) / 2) ?: "hijo",
                ),
            )
        }
        return superChild(location, dirty)
    }

    /** Take the dirty rects of the last frames, as `[l, t, r, b]` of the panel canvas, and the tag of the
     *  biggest rect. Taken by the frame source in one shot, and consumed here (the next frame abre ventana
     *  nueva). */
    fun takeDirty(): Pair<List<IntArray>, String> {
        var best = -1L
        var tag = ""
        val rects = ArrayList<IntArray>(marks.size)
        for (m in marks) {
            rects.add(intArrayOf(m.r.left, m.r.top, m.r.right, m.r.bottom))
            val a = (m.r.right - m.r.left).toLong() * (m.r.bottom - m.r.top).toLong()
            if (a > best) { best = a; tag = m.tag }
        }
        marks.clear()
        return rects to tag
    }

    /** Take the flag: true when the cached layer must be painted again. Taken by the frame source when
     *  the layer is painted, never by the dirty check (a check that consumes the flag would drop the
     *  repaint on a tick that skipped the frame). */
    fun takePanelDirty(): Boolean {
        val d = panelDirty
        panelDirty = false
        return d
    }

    /** Peek the flag: the dirty check asks, and the frame source takes. */
    fun peekPanelDirty(): Boolean = panelDirty
}
