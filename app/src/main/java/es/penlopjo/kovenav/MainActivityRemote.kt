package es.penlopjo.kovenav

import android.content.Context
import android.os.PowerManager
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RemoteUiFocus

/**
 * The menu ring door of `MainActivity.onStop`, split out because `MainActivity` sits at the
 * 600-line limit (hard rule 9): the ring is its own surface.
 *
 * The ring leaves the list only when the screen is on — the route card or another app covers
 * KoveNav, and `●` must not press a tile hidden behind it. With the screen off the ring stays:
 * the rider still uses the QXS remote from the pocket, and the focused control is the ring's
 * memory, so waking the screen brings the ring back to the tile they left it on
 * (field 2026-12-09). The screen is read with `PowerManager.isInteractive`, not with
 * `KoveState.phoneAwake`: with the phone alone no mirror stamps that flag, so it would stay
 * at its default `true` and the ring would die on every screen off.
 */
internal fun MainActivity.releaseMenuRing() {
    val screenOn = (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
    if (RemoteUiFocus.dropRingOnStop(screenOn)) {
        RemoteUiFocus.dropOwner("main")
    } else {
        KoveLog.add("mando", "pantalla apagada: el anillo del menu sigue vivo: ● acciona y el foco se guarda")
    }
}