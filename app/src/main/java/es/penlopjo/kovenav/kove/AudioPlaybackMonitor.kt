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
    private val startupWarnMillis: Long = DEFAULT_STARTUP_WARN_MS,
) {

    private var registered = false

    /** The debounce re-evaluation post. Cancelled and re-posted on every event and removed on
     *  [unregister], so a stopped service leaves no tick firing against a stale controller. */
    private val tick = Runnable { controller.tick() }

    /**
     * Startup safety net (field 2026-12-09): the startup guard's no-music streak is seeded when the
     * controller yields at start, but the streak is only *observed* when the controller is driven.
     * If no playback callback ever arrives (nothing changes), the guard would never release and a
     * false startup yield would sit forever. This one post evaluates the streak one debounce after
     * the start, so the false yield heals itself. Cancelled on [unregister] like [tick].
     */
    private val startupHealTick = Runnable {
        val action = controller.tick()
        KoveLog.add("mando", "tick de arranque: acción=$action estado=${stateProvider()}")
    }

    /**
     * Field tripwire (asked for after the 2026-12-09 bench): if we are STILL in YIELDED with zero
     * media configs [startupWarnMillis] after a startup yield, the no-music self-heal did not run
     * (or something keeps re-yielding). One log line so a field report shows it without a live debug.
     */
    private val startupStuckCheck = Runnable {
        val state = stateProvider()
        val usages = audioManager.activePlaybackConfigurations
            .map { it.audioAttributes?.usage ?: OtherPlaybackTracker.USAGE_UNKNOWN }
        if (state == ClaimPolicy.State.YIELDED && controller.filteredCount(usages) == 0) {
            KoveLog.add("mando", "AVISO: YIELDED ${startupWarnMillis}ms con 0 reproducciones; el auto-chequeo no reclamó")
        }
    }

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

    /**
     * Posts the one-shot startup heal tick after [debounceMillis]. Called right after the controller
     * starts in YIELDED, so the no-music streak is evaluated by time even with no callbacks.
     */
    fun postStartupHealTick() {
        handler.postDelayed(startupHealTick, debounceMillis)
    }

    /** Posts the one-shot startup stuck tripwire after [startupWarnMillis]. */
    fun postStartupStuckCheck() {
        handler.postDelayed(startupStuckCheck, startupWarnMillis)
    }

    /** Unregisters the callback and cancels the pending tick. Idempotent. */
    fun unregister() {
        if (!registered) return
        runCatching { audioManager.unregisterAudioPlaybackCallback(callback) }
        handler.removeCallbacks(tick)
        handler.removeCallbacks(startupHealTick)
        handler.removeCallbacks(startupStuckCheck)
        registered = false
    }

    companion object {
        /** How long after a startup yield before the "still YIELDED with 0 playbacks" tripwire fires. */
        const val DEFAULT_STARTUP_WARN_MS = 30_000L
    }
}