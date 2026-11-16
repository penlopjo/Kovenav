package es.penlopjo.kovenav.ui

import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.ui.theme.GoogleRed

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
 * [remoteUiRing] paints the red border on the ringed control, on the screen that is in
 * front, and **only in modo UI**: in modo mapa ▲▼◀▶ are the zoom and the layers, so a red
 * border sitting on a tile says the ring is live when it is not. The ringed control is
 * remembered, so going back to UI mode repaints the border where it was.
 *
 * [RemoteUiScreen] announces the mode with a toast, because `●` long is the only way
 * between the two modes and the rider reads the switch on the phone, not in the app log.
 * When the phone sleeps, the toast is invisible, so the panel prints the mode on its own
 * canvas (see `TftPanelOverlay.paintRing`).
 */

/** Provided once per activity, so the controls of each screen are namespaced. */
@Composable
fun RemoteUiScreen(owner: String, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val mode by RemoteControlManager.mode.collectAsState()
    // The toast is the mode switch under the gloves: the rider is on the bike, and the line
    // that says what ▲▼◀▶ and `●` do next has to be on the screen at the moment of the
    // switch, not in a log the rider reads at home.
    LaunchedEffect(mode) {
        Toast.makeText(
            ctx,
            if (mode == RemoteControlManager.Mode.UI)
                "Modo UI: ▲▼◀▶ mueven el anillo · ● acciona"
            else
                "Modo mapa: ▲▼ zoom · ◀▶ capas / paradas · ● centrar y voz",
            Toast.LENGTH_SHORT,
        ).show()
    }
    CompositionLocalProvider(LocalRemoteUiOwner provides owner) { content() }
}

/** The screen that owns the controls being composed. Provided once per activity. */
val LocalRemoteUiOwner = compositionLocalOf { "" }

@Composable
fun Modifier.remoteUiTarget(id: String, label: String, onActivate: () -> Unit): Modifier {
    val owner = LocalRemoteUiOwner.current
    val active by RemoteUiFocus.activeOwner.collectAsState()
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
    DisposableEffect(fullId, owner, active, bounds) {
        val b = bounds
        if (owner == active && b != null) {
            RemoteUiFocus.register(
                RemoteUiFocus.Target(
                    owner = owner,
                    // The key is the word **without** the screen prefix, and it is the same
                    // word the panel's chip of the same control carries, so the ring is drawn
                    // on the phone and on the TFT with one state.
                    key = id,
                    label = label,
                    left = b.left,
                    top = b.top,
                    right = b.right,
                    bottom = b.bottom,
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
fun Modifier.remoteUiRing(id: String, radius: Dp = 12.dp): Modifier {
    val focused by RemoteUiFocus.focused.collectAsState()
    val mode by RemoteControlManager.mode.collectAsState()
    // The border is drawn **only in modo UI**: in modo mapa ▲▼◀▶ are the zoom and the
    // layers, so a red border on a tile says the ring is live when it is not. The ringed
    // control is kept, so returning to UI mode paints the border where it was.
    //
    // The match is on the **key**, not on the namespaced id: the same key is painted on the
    // phone chip and on the panel chip, so the ring travels with the mirror and the rider
    // reads it on the bike screen while the phone is awake.
    return if (mode == RemoteControlManager.Mode.UI && focused == id) {
        // Google red, 3 dp: the ring has to read against the white chip of the day map and
        // the dark chip of the night map with the same colour, and red is the accent the
        // rider already associates with the stop.
        this.then(Modifier.border(3.dp, GoogleRed, RoundedCornerShape(radius)))
    } else {
        this
    }
}
