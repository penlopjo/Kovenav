package es.penlopjo.kovenav.kove

import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import es.penlopjo.kovenav.core.ClaimPolicy
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.OtherPlaybackTracker

/**
 * Android side of the "is another app playing?" detection (commit 3b, wired in 3c). Registers an
 * [AudioManager.AudioPlaybackCallback] on an explicit main-Looper [Handler], pulls the `usage` of
 * every live playback config and feeds [MediaClaimController], which decides the claim and runs
 * the executor (reclaim / yield). The monitor drives time: it feeds the controller on every
 * callback and posts a debounce tick — cancelled and re-posted per event, removed on [unregister]
 * — so the final "other playback stopped" flip lands even when a track ends without a new callback.
 *
 * Every callback is logged with the **raw** count (how many configs arrived), the **filtered**
 * count (how many passed the usage filter), the claim state and the controller's action. That
 * turns the pending field check into a probe: run it with the silent track on and nothing else
 * playing — filtered = 1 means our own track is listed (the CLAIMED threshold stays `>= 2`);
 * filtered = 0 means it is not (the threshold must drop to `>= 1`).
 *
 * **Known limit — no playback-state filter**: `AudioPlaybackConfiguration` in the android-37 jar
 * only exposes `audioAttributes` reliably, so every config is counted by usage regardless of
 * whether it is actually playing. If a paused app keeps appearing in the list, the monitor counts
 * it as active and the policy would yield for no reason. Whether this MIUI does that is unknown and
 * the field probe did not cover it; the log above will show it if it happens, and the fix (filter by
 * playback state) would come then — the same way the MIUI "re-affirm" hypothesis is parked in
 * [ClaimPolicy] until an empirical test.
 */
class AudioPlaybackMonitor(
    private val audioManager: AudioManager,
    private val handler: Handler,
    private val controller: MediaClaimController,
    private val debounceMillis: Long,
    private val stateProvider: () -> ClaimPolicy.State,
) {

    private var registered = false

    /** The debounce re-evaluation post. Cancelled and re-posted on every event and removed on
     *  [unregister], so a stopped service leaves no tick firing against a stale controller. */
    private val tick = Runnable { controller.tick() }

    private val callback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            val usages = configs.map { it.audioAttributes?.usage ?: OtherPlaybackTracker.USAGE_UNKNOWN }
            val raw = usages.size
            val filtered = controller.filteredCount(usages)
            val state = stateProvider()
            val action = controller.onEvent(usages)
            // A track that ends arrives without a new callback, so the final flip needs this tick
            // once the debounce elapses. One post at a time: cancel the pending before re-posting.
            handler.removeCallbacks(tick)
            handler.postDelayed(tick, debounceMillis)
            KoveLog.add(
                "mando",
                "reproducción: crudo=$raw filtrado=$filtered estado=$state acción=$action",
            )
        }
    }

    /** Registers the callback. Idempotent: a second call is a no-op, so a restart cannot leave two. */
    fun register() {
        if (registered) return
        audioManager.registerAudioPlaybackCallback(callback, handler)
        registered = true
    }

    /** Unregisters the callback and cancels the pending tick. Idempotent. */
    fun unregister() {
        if (!registered) return
        runCatching { audioManager.unregisterAudioPlaybackCallback(callback) }
        handler.removeCallbacks(tick)
        registered = false
    }
}