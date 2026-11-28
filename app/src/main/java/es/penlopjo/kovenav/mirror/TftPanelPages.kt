package es.penlopjo.kovenav.mirror

import android.view.View
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RemoteUiKeys

/** The first row of the page window, clamped when a list gets shorter. */
internal fun PanelRing.pageStart(key: String, total: Int, perPage: Int): Int {
    val lastPage = maxOf(0, (total - 1) / perPage)
    val page = (pages[key] ?: 0).coerceIn(0, lastPage)
    pages[key] = page
    return page * perPage
}

/** A section that fits has no off-screen rows and needs no scroll viewport. */
internal fun PanelRing.sectionViewport(
    key: String,
    label: String,
    v: View,
    total: Int,
    perPage: Int,
    vertical: Boolean,
    rowsOf: () -> List<List<String>>,
) {
    if (total <= perPage) {
        if (key == RemoteUiKeys.SECTION_TFT_TILES) pendingTileFocus = null
        sections.remove(key)
        viewportSection.remove(key)
        return
    }
    sections[key] = PanelRing.SectionSpec(key, label, v, total, perPage, vertical, rowsOf)
    viewportSection[key] = currentSection
}

/** Moves a page; the adjacent key takes focus after the new page has been measured. */
internal fun PanelRing.scrollPage(s: PanelRing.SectionSpec, dRow: Int, dCol: Int): Boolean {
    val d = if (s.vertical) dRow else dCol
    if (d == 0) return false
    val lastPage = (s.total - 1) / s.perPage
    val next = (pages[s.key] ?: 0) + d
    if (next < 0 || next > lastPage) return false
    if (s.key == RemoteUiKeys.SECTION_TFT_TILES) {
        pendingTileFocus = RemoteUiFocus.focused.value?.let {
            RemoteUiFocus.keyUnderRing(s.rowsOf(), it, d)
        }
    }
    pages[s.key] = next
    rerender()
    return true
}
