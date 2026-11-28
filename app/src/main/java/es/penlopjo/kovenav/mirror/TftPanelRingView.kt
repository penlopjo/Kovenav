package es.penlopjo.kovenav.mirror

import android.view.View
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RemoteUiFocus.UiRect

/**
 * **La geometría del anillo, sola.** Sale de `TftPanelRing.kt` por la regla dura 9 de AGENTS.md, y por la
 * norma dura 4: la rect del anillo es la vista medida **recortada por lo que la clipa** (las ventanas de
 * `PanelSkin.Clip`, la tira de arriba y la de abajo), y la sección del mando es la rect que la panel
 * realmente pinta. Un anillo que presupuesta la rect pinta teclas que el rider no ve.
 */
/**
 * **El rect de una sección.** La unión de las vistas que la sección pinta (su viewport y sus claves
 *  dinámicas), en el espacio del lienzo de la panel. Es **el área que la sección paga**: la frame recorta
 *  el `draw` a la unión de los rects de las secciones que cambió, y no a los rects que sube el sistema de
 *  vistas (la raíz se invalida entera a 1 Hz sin cambio de contenido, `quien raiz` en
 *  `tmp/bench/2026-11-27-bank19/`). Una sección con todas sus vistas `GONE` no paga nada. */
internal fun PanelRing.sectionRect(section: String): IntArray? {
    var l = Int.MAX_VALUE; var t = Int.MAX_VALUE; var r = -1; var b = -1
    fun add(v: View) {
        val vis = visibleInOverlay(v) ?: return
        l = minOf(l, vis.left.toInt()); t = minOf(t, vis.top.toInt())
        r = maxOf(r, vis.right.toInt()); b = maxOf(b, vis.bottom.toInt())
    }
    sections.keys.filter { viewportSection[it] == section }.forEach { sections[it]?.view?.let(::add) }
    ringAll.keys.filter { dynamicSection[it] == section }.forEach { ringAll[it]?.view?.let(::add) }
    if (r < 0 || b < 0) return null
        return intArrayOf(l, t, r, b)
    }
/**
 * The position of a view in this overlay's coordinates, **cut by what clips it**: the chips
 * live inside the cards and the rows, so the ring rect is the view's rect **plus** the
 * offsets of its parents (minus their scroll), and then the intersection of every window that
 * clips it:
 *
 * - every [PanelSkin.Clip] container the view lives in (a plain `LinearLayout` does not clip,
 *   so a list taller than its slot paints over the strip the Kove HUD draws on top of the
 *   video);
 * - the band the rider can see: `topStrip` (128 px, the turn arrow) and `bottomStrip`
 *   (256 px, the bike data) are the HUD of the manillar, and a row that lands under them is
 *   **not on the bike screen**.
 *
 * `null` when the window leaves nothing of the view: a key registered at a rect the rider
 * cannot see is the dead button the rider reads when they press `●` (P2 of the TODO list),
 * so it never enters the ring, and the ring that was on it moves to what is drawn.
 */
internal fun PanelRing.visibleInOverlay(v: View): UiRect? {
    var r = UiRect(v.left.toFloat(), v.top.toFloat(), v.right.toFloat(), v.bottom.toFloat())
    val clips = ArrayList<UiRect>()
    var p = v.parent
    while (p is View && p !== root) {
        // A container that is GONE draws **nothing** of what is inside it, so a row of a closed
        // card is not on the bike screen: the key registered at its rect is the dead button `●`
        // presses with no answer on the screen (the same rule the strip and the `Clip` windows
        // answer), and the ring that was on it goes out with the container.
        if (p.visibility != View.VISIBLE) return null
        val dx = (p.left - p.scrollX).toFloat()
        val dy = (p.top - p.scrollY).toFloat()
        r = RemoteUiFocus.shift(r, dx, dy)
        // The clips collected below are in the coordinate space we are leaving, so they move
        // with the rect on every parent.
        for (i in clips.indices) clips[i] = RemoteUiFocus.shift(clips[i], dx, dy)
        if (p is PanelSkin.Clip) {
            clips.add(
                UiRect(
                    (p.left - p.scrollX).toFloat(),
                    (p.top - p.scrollY).toFloat(),
                    (p.right - p.scrollX).toFloat(),
                    (p.bottom - p.scrollY).toFloat(),
                ),
            )
        }
        p = p.parent
    }
    clips.add(
        UiRect(
            0f,
            topStrip.toFloat(),
            root.width.toFloat(),
            (root.height - bottomStrip).toFloat(),
        ),
    )
    var out = r
    for (c in clips) out = RemoteUiFocus.visibleRect(out, c) ?: return null
    return out
}
