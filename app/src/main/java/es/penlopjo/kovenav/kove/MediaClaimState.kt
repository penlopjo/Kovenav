package es.penlopjo.kovenav.kove

import es.penlopjo.kovenav.core.ClaimPolicy

/**
 * The claim state shared between the playback monitor (which reads it) and the controller (which
 * writes it).
 *
 * Single writer: the controller (commit 3c) is the only site that transitions it; the monitor only
 * reads through its read-only `stateProvider`. Everything runs on the main looper — the monitor
 * callback is dispatched through the service's main-Looper `Handler` — so no lock is needed. The
 * field is `@Volatile` as a cheap guard in case anything ever reads it off the main thread.
 *
 * Its lifecycle follows the service that owns it: `MirrorService` resets it to
 * [ClaimPolicy.State.IDLE] when it stops, so a restarted service starts clean and never inherits a
 * stale `YIELDED`.
 */
class MediaClaimState {

    @Volatile
    var state: ClaimPolicy.State = ClaimPolicy.State.IDLE
}