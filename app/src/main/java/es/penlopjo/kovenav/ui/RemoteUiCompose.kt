package es.penlopjo.kovenav.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RemoteUiFocus.UiRect
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.ui.kovePalNow
import kotlinx.coroutines.launch
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveStroke

/**
 * The two Compose sides of the QXS-001 focus ring (see [RemoteUiFocus]).
 *
 * [remoteUiTarget] registers the control with the bounds it is measured at, and unregisters
 * it when it leaves the screen, so the focus list is **the screen the rider is looking at**:
 * a chip outside the scroll viewport is not composed, so it is not in the list, and a card
 * that closes takes its buttons out of the ring with no manual table.
 *
 * The screen is namespaced by [LocalRemoteUiOwner], which each activity provides (`main`
 * in [MainActivity], `map` in [MapPreviewActivity]) and answers in `onResume` / `onPause`
 * with [RemoteUiFocus.activeOwner]. The gate is not decoration: measured on the phone, the
 * composition of the activity behind keeps running, so the tiles of the main menu stayed in
 * the ring while the rider was on the map (`modo UI: foco en Conexión con la moto`), and `●`
 * pressed a tile nobody could see.
 *
 * The control is registered as **(owner, key)**, and the key is the word the same control
 * carries on the Kove panel (see `mirror/TftRemoteUi.kt`), so [remoteUiRing] painting on the
 * key draws **one ring on two screens**: with the phone awake the rider sees the ring on the
 * phone and, mirrored, on the screen of the bike; with the phone asleep the panel is the
 * screen the ring walks and `●` fires.
 *
 * [remoteUiRing] paints the ring border on the ringed control, on the screen that is in
 * front, and **only in modo UI**: in modo mapa(zoom) ▲▼ are the zoom and in modo mapa(paneo) the
 * four cursor keys walk the camera, so a focus border sitting on a tile says the ring is live when it
 * is not. The ringed control is remembered, so going back to UI mode repaints the border where it
 * was.
 *
 * **The visible rect, not the composed rect** (see the rule in [RemoteUiFocus]): a section
 * publishes its own visible rect as [LocalUiClip], and a control registers the rect that
 * survives inside that clip. `verticalScroll` composes every child and a `LazyList` composes the
 * rows of its buffer, so the rows outside the window have bounds, and bounds that are outside
 * the card the rider is looking at are not the ring. A chip below the `heightIn` of the layers
 * panel, and a row composed in the lazy buffer of a list, are the two measured holes (P2 of
 * `TODO-mando-ui.md`), and the clip is what closes them.
 *
 * The mode toast is **not** painted here: `● long` cycles the three modes (there is no `✥` tile
 * any more), and the door that changes them is `RemoteControlManager.switchMode`, so the toast lives on the press (see
 * `RemoteControlManager.toast`). Announcing the mode from the composition made the
 * toast of the default mode jump at launch and at every screen change, because
 * [RemoteUiScreen] composes on the main screen, on the map screen and on the panel, and each one
 * re-read the mode that was already set.
 *
 * When the phone sleeps, the toast is invisible, so the panel prints the mode on its own
 * canvas (see `TftPanelOverlay.paintRing`).
 */

/**
 * Provided once per activity, so the controls of each screen are namespaced.
 *
 * It also puts the **Android arrow atrás** on the same door as `● doble` of the remote: the back
 * button runs [RemoteUiFocus.escape], which is the ladder of the screen in front (the menu closes
 * the expanded log and the sub-screens, the map closes its panels, and only at the root of the menu
 * the screen leaves). One surface, one door: a rider who taps the phone arrow and a rider who presses
 * `● doble` twice get the same level back, the same log line and the same words, and the app is never
 * killed by the arrow (`MainActivity` minimises at the root, see `onBack`).
 */
@Composable
fun RemoteUiScreen(owner: String, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalRemoteUiOwner provides owner) { content() }
    BackHandler { RemoteUiFocus.escape("el botón atrás del móvil") }
}

/** The screen that owns the controls being composed. Provided once per activity. */
val LocalRemoteUiOwner = compositionLocalOf { "" }

/**
 * The window a control is **seen** inside. The default is the whole screen: a control that is
 * not inside a scroll container (the tile column, the pill, the buttons of the menu) is seen
 * whole. A scroll section publishes its own measured rect here, so a row composed outside the
 * window (the lazy buffer, the content a `verticalScroll` composes below the card) is cut out of
 * the ring by [remoteUiTarget].
 */
val LocalUiClip = compositionLocalOf { RemoteUiFocus.FULL_SCREEN }

@Composable
fun Modifier.remoteUiTarget(id: String, label: String, onActivate: () -> Unit): Modifier {
    val owner = LocalRemoteUiOwner.current
    val active by RemoteUiFocus.activeOwner.collectAsState()
    val clip = LocalUiClip.current
    // Namespaced id: the two screens share glyphs (`◎` in the map, `◎` in a future screen),
    // and the label the rider hears (`modo UI: foco en Gasolinera`) stays the screen's word.
    val fullId = "$owner::$id"
    var bounds by remember { mutableStateOf<Rect?>(null) }
    // The effect key carries `active`, so covering the screen (the activity pauses) runs the
    // dispose and the whole screen leaves the ring; uncovering it re-registers on the next
    // layout pass.
    //
    // The lambda the ring runs must be the lambda of **this** recomposition, not the one
    // that was registered. A toggle chip captures the value it was composed with
    // (`MapBtn("🚗", …, { onTraffic(!traffic) })`), and pressing it does not change its
    // bounds, so the effect keys never change: the registered lambda kept writing the
    // toggle with the value from **before** the press, and `●` on Tráfico read as nothing
    // happening (traffic ON, ringed, press → `onTraffic(!false)` = ON, the panel answers
    // no change). The holder is refreshed on every recomposition, and what is registered
    // is a door that reads it, so `●` always presses the chip with the current state.
    val action = remember { mutableStateOf(onActivate) }
    LaunchedEffect(onActivate) { action.value = onActivate }
    DisposableEffect(fullId, owner, active, bounds, clip) {
        val b = bounds
        // The rect the rider sees, not the rect the layout pass measured: a control composed
        // outside its scroll window has bounds, and a key registered on those bounds is a key
        // `●` presses with no answer on screen. The clip is the window of the section the
        // control lives in (see [LocalUiClip]), and `onDispose` takes the key out of the ring
        // when the row leaves the window, so `focused` cannot stay on a key that is not drawn.
        val vis = b?.let { RemoteUiFocus.visibleRect(UiRect(it.left, it.top, it.right, it.bottom), clip) }
        if (owner == active && vis != null) {
            RemoteUiFocus.register(
                RemoteUiFocus.Target(
                    owner = owner,
                    // The key is the word **without** the screen prefix, and it is the same
                    // word the panel's chip of the same control carries, so the ring is drawn
                    // on the phone and on the TFT with one state.
                    key = id,
                    label = label,
                    left = vis.left,
                    top = vis.top,
                    right = vis.right,
                    bottom = vis.bottom,
                    // Read at the press, through the holder, so the stale capture is out
                    // of the ring.
                    onActivate = { action.value?.invoke() },
                ),
            )
        }
        onDispose { RemoteUiFocus.unregister(owner, id) }
    }
    return this.then(
        Modifier.onGloballyPositioned { coords -> bounds = coords.boundsInRoot() },
    )
}

@Composable
fun Modifier.remoteUiRing(id: String, radius: Dp = KoveSpace.MD.dp): Modifier {
    val focused by RemoteUiFocus.focused.collectAsState()
    val mode by RemoteControlManager.mode.collectAsState()
    val ownerInFront by RemoteUiFocus.activeOwner.collectAsState()
    // The border is drawn while the **ring is live** (see [RemoteControlManager.ringLive]):
    // modo UI on the screens that show a map, and any mode on the screens that do not — the
    // two map modes only exist on the mapa of the phone and on the panel, so the menu with
    // a map mode set still works the ring and paints the border (see the gate of
    // `RemoteControlManager.switchMode`). In modo mapa on a map screen ▲▼◀▶ are the camera
    // and the layers, so a ring border on a tile would say the ring is live when it is not.
    // The ring takes the palette ring: CartoDroid's flash yellow `#FFFF00` (`RingDay` /
    // `RingNight`), 19.6:1 on the card of both modes (the card is dark by day and by night, see
    // `CardLight` / `CardNight`). It is the colour CRTDRD flashes a selected feature with.
    // The ringed control is kept, so returning to a live answer paints the border where it was.
    //
    // The match is on the **key**, not on the namespaced id: the same key is painted on the
    // phone chip and on the panel chip, so the ring travels with the mirror and the rider
    // reads it on the bike screen while the phone is awake.
    return if (RemoteControlManager.ringLive(mode, ownerInFront) && focused == id) {
        // The palette ring, 3 dp: brown by day, yellow at night (see `RingDay` / `RingNight`).
        this.then(Modifier.border(KoveStroke.RING.dp, kovePalNow().ring, RoundedCornerShape(radius)))
    } else {
        this
    }
}

/**
 * The **scroll door** of a section, and the **visible rect** of its rows (see the scroll
 * fallback and the visible rect rule of [RemoteUiFocus]).
 *
 * A section registers its visible rect and one step. When the ring is at the edge of the
 * section, the rows that are not composed are not in the ring, and pressing the direction that
 * has no control is the rider's request to bring them in, so the list scrolls one row and the
 * rows outside enter the ring.
 *
 * [key] is the **section** id (`chips`, `results`, `waypoints`…), and it is not a ring key: the
 * ring lands on a row **inside** a section, never on the section. The id is shared with the
 * panel's page window, so the section that scrolls on the phone is the section that paginates on
 * the bike screen.
 *
 * Lazy lists scroll **one item per press**, which is the rhythm the rider feels: the ▲▼ of the
 * QXS-001 auto-repeat at ~155 ms, so holding ▲ walks the list at ~6 rows per second. The step
 * returns true when the list moved, so the log answers `no hay nada más en esa dirección` at the
 * end of the list instead of a silent press.
 *
 * [rowsOf] is the rows of the section in list order (see `RemoteUiKeys.rowsOf*`), so the press of
 * a direction that has no row answers with the key that arrives **under the ring**: the rows shift
 * by one, the ring keeps its screen position, and the ring is painted on the row that arrives.
 *
 * ## Why a section is a composable and not a `Modifier`
 *
 * The visible rect has to reach the controls **inside** the section, and a `Modifier` cannot
 * publish a `CompositionLocal`. The two measured holes of P2 are exactly the two kinds of rows
 * a scroll container composes and does not draw: the rows below the `heightIn` card of the
 * layers panel (`verticalScroll` composes **every** child), and the rows in the buffer of a lazy
 * list. The section publishes its own rect in [LocalUiClip]; [remoteUiTarget] cuts every control
 * inside it by that rect, and the key of a row that is cut out goes out of the ring with the row.
 */
@Composable
private fun uiSectionClip(
    key: String,
    label: String,
    bounds: Rect,
    step: (Int, Int) -> Boolean,
    pageLabel: () -> String,
    keyAt: (String, Int, Int) -> String?,
): UiRect {
    val owner = LocalRemoteUiOwner.current
    val active = RemoteUiFocus.activeOwner.collectAsState().value == owner
    DisposableEffect(owner, key, label, bounds, active, step, pageLabel, keyAt) {
        if (active && bounds != Rect.Zero) {
            RemoteUiFocus.registerViewport(
                RemoteUiFocus.Viewport(
                    owner = owner,
                    key = key,
                    label = label,
                    left = bounds.left,
                    top = bounds.top,
                    right = bounds.right,
                    bottom = bounds.bottom,
                    onScroll = step,
                    // The page words the rider reads, and the section knows them: RemoteUiFocus
                    // has no idea of the size of a Compose list.
                    pageLabel = pageLabel,
                    keyAt = keyAt,
                )
            )
        }
        onDispose { RemoteUiFocus.unregisterViewport(owner, key) }
    }
    // The rect the section is seen at, inside the window that clips it: the layers panel is a
    // scroll section, and its alternatives list is a section **inside** it, so the clips nest.
    val parent = LocalUiClip.current
    if (bounds == Rect.Zero) return parent
    return RemoteUiFocus.visibleRect(UiRect(bounds.left, bounds.top, bounds.right, bounds.bottom), parent)
        // A section the parent clip erases has nothing drawn: the empty rect cuts every row of
        // its buffer out of the ring, exactly as the section itself is not on screen.
        ?: UiRect(0f, 0f, 0f, 0f)
}

/** A vertical lazy section: the door, the page words and the clip of its rows. */
@Composable
fun RemoteUiLazyColumn(
    key: String,
    label: String,
    state: LazyListState,
    rowsOf: () -> List<List<String>> = { emptyList() },
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(0.dp),
    content: LazyListScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    var bounds by remember { mutableStateOf(Rect.Zero) }
    /** The row the list is about to draw first: the page words the rider reads are the page that
     *  arrives, not the page the list is on when the press lands. */
    var target by remember { mutableStateOf(state.firstVisibleItemIndex) }
    val step: (Int, Int) -> Boolean = { dRow, dCol ->
        val li = state.layoutInfo
        val visible = li.visibleItemsInfo.size
        if (dRow == 0 || li.totalItemsCount <= visible) {
            false
        } else {
            val cur = state.firstVisibleItemIndex
            val next = (cur + dRow).coerceIn(0, li.totalItemsCount - visible)
            if (next == cur) {
                false
            } else {
                target = next
                scope.launch { state.animateScrollToItem(next) }
                true
            }
        }
    }
    val clip = uiSectionClip(
        key,
        label,
        bounds,
        step,
        pageLabel = {
            val li = state.layoutInfo
            val first = target + 1
            val last = (target + li.visibleItemsInfo.size).coerceAtMost(li.totalItemsCount)
            "filas $first–$last de ${li.totalItemsCount}"
        },
        keyAt = { fromKey, dRow, dCol ->
            RemoteUiFocus.keyUnderRing(rowsOf(), fromKey, dRow)
        },
    )
    CompositionLocalProvider(LocalUiClip provides clip) {
        LazyColumn(
            state = state,
            modifier = modifier.onGloballyPositioned { coords -> bounds = coords.boundsInRoot() },
            contentPadding = contentPadding,
            verticalArrangement = verticalArrangement,
            content = content,
        )
    }
}

/** A horizontal lazy section (the chips row, the category chips): ▲▼ are not its axis, so the
 *  door reads the column of the press. */
@Composable
fun RemoteUiLazyRow(
    key: String,
    label: String,
    state: LazyListState,
    rowsOf: () -> List<List<String>> = { emptyList() },
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.spacedBy(0.dp),
    content: LazyListScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    var bounds by remember { mutableStateOf(Rect.Zero) }
    var target by remember { mutableStateOf(state.firstVisibleItemIndex) }
    val step: (Int, Int) -> Boolean = { dRow, dCol ->
        val li = state.layoutInfo
        val visible = li.visibleItemsInfo.size
        if (dCol == 0 || li.totalItemsCount <= visible) {
            false
        } else {
            val cur = state.firstVisibleItemIndex
            val next = (cur + dCol).coerceIn(0, li.totalItemsCount - visible)
            if (next == cur) {
                false
            } else {
                target = next
                scope.launch { state.animateScrollToItem(next) }
                true
            }
        }
    }
    val clip = uiSectionClip(
        key,
        label,
        bounds,
        step,
        pageLabel = {
            val li = state.layoutInfo
            val first = target + 1
            val last = (target + li.visibleItemsInfo.size).coerceAtMost(li.totalItemsCount)
            "filas $first–$last de ${li.totalItemsCount}"
        },
        keyAt = { fromKey, dRow, dCol ->
            RemoteUiFocus.keyUnderRing(rowsOf(), fromKey, dCol)
        },
    )
    CompositionLocalProvider(LocalUiClip provides clip) {
        LazyRow(
            state = state,
            modifier = modifier.onGloballyPositioned { coords -> bounds = coords.boundsInRoot() },
            contentPadding = contentPadding,
            horizontalArrangement = horizontalArrangement,
            content = content,
        )
    }
}

/** The same door for a section that scrolls in a `ScrollState` (the layers panel, the root of the
 *  menu), with a step of [stepPx] pixels (one row of the panel). Its rows carry no keys, so `keyAt`
 *  answers `null` and the ring stays on its key. The clip is what closes the hole P2 measured: the
 *  panel is `heightIn(max = maxH)` + `verticalScroll`, so the chips below the card were composed,
 *  measured and **registered**, and the ring pressed them with no answer on screen.
 *
 * The rect is **measured** by `onGloballyPositioned` on the scroll container itself (the viewport
 * the content scrolls inside, not the content), exactly as the two lazy sections measure theirs.
 * Without this measurement `bounds` stays `Rect.Zero`, the section publishes no clip and registers
 * no viewport, and `verticalScroll` keeps composing every child below the card into the ring — the
 * chip below the fold is registered and `●` presses it with nothing on screen. That is P2, and it
 * is the difference between a section that publishes its window and a `verticalScroll` with a name. */
@Composable
fun RemoteUiScrollColumn(
    key: String,
    label: String,
    state: ScrollState,
    stepPx: Int,
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val step: (Int, Int) -> Boolean = { dRow, dCol ->
        val d = if (dRow != 0) dRow else dCol
        val next = (state.value + d * stepPx).coerceIn(0, state.maxValue)
        if (next == state.value) {
            false
        } else {
            scope.launch { state.animateScrollTo(next) }
            true
        }
    }
    val clip = uiSectionClip(
        key,
        label,
        bounds,
        step,
        pageLabel = {
            // The panel scrolls in pixels, so the page words are the pixel window: the rider
            // reads `recorrido 120 px de 480 px`.
            val h = bounds.height.toInt()
            "${state.value}–${state.value + h} de ${state.maxValue + h}"
        },
        keyAt = { _, _, _ -> null },
    )
    CompositionLocalProvider(LocalUiClip provides clip) {
        Column(
            modifier = modifier
                // The **viewport** of the scroll, measured on the container: `boundsInRoot` of the
                // node that `verticalScroll` constrains is the window the content scrolls inside.
                .onGloballyPositioned { coords -> bounds = coords.boundsInRoot() }
                .verticalScroll(state),
            verticalArrangement = verticalArrangement,
            content = content,
        )
    }
}

/**
 * The page line a lazy section prints when it has rows outside the viewport: the rider (and the
 * log) has to know that the list continues, and that ▲▼ bring the rows in. Nothing is printed
 * when every row fits, because then the section is the whole list and the ring covers it.
 */
@Composable
fun RemoteUiScrollHint(state: LazyListState, night: Boolean, label: String) {
    val li = state.layoutInfo
    if (li.totalItemsCount <= li.visibleItemsInfo.size) return
    val first = state.firstVisibleItemIndex + 1
    val last = (state.firstVisibleItemIndex + li.visibleItemsInfo.size).coerceAtMost(li.totalItemsCount)
    Text(
        "▲▼◀▶ traen las filas de $label: $first–$last de ${li.totalItemsCount}",
        fontSize = KoveSp.META.sp,
        color = kovePalNow(night).soft,
        modifier = Modifier.padding(horizontal = KoveSpace.MD.dp),
    )
}
