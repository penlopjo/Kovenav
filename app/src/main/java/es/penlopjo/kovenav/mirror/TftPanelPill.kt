package es.penlopjo.kovenav.mirror

import android.view.View
import es.penlopjo.kovenav.core.KoveState

/**
 * **La píldora pintada de la Kove, sola.** Sale de `TftPanelOverlay.kt` por la regla dura 9 de AGENTS.md:
 * la píldora es la **puerta** de la fila de chips (norma dura 2, una superficie una clave), y su puerta de
 * estado vive con ella: la misma [SearchRules] que el teléfono lee, para que la píldora desaparezca en los
 * dos aparatos al mismo toque.
 */
internal fun TftPanelOverlay.renderPill(p: PanelSkin.Pal) {
    // The pill is drawn **only with an empty card** ([SearchRules], the rider's rule of 2026-11-23:
    // *con la ruta cargada la búsqueda no debe aparecer*), and `UI en TFT` off takes the pill out of
    // the bike screen with the planning cards. The gate is the shared state, so the phone hides the
    // pill and the panel hides it at the same press, and `pill` View.GONE puts the `P` key out of the ring
    // (an ancestor is View.GONE, see [PanelRing.visibleInOverlay]): a key with nothing behind it is the
    // dead button of P2, and the ring must refuse it.
    val drawn = KoveState.tftUiMirror.value && KoveState.searchSurfaceAllowed()
    pill.visibility = if (drawn) View.VISIBLE else View.GONE
    if (!drawn) return
    pill.paint(p)
    pillLens.setTextColor(p.ink)
    val q = KoveState.searchQuery.value
    pillText.text = if (q.isEmpty()) "Buscar lugar…" else q
    pillText.setTextColor(if (q.isEmpty()) p.soft else p.ink)
    pillClear.visibility = if (q.isEmpty()) View.GONE else View.VISIBLE
    pillClear.setTextColor(p.accent)
    pillMic.setTextColor(p.accent)
}

