package es.penlopjo.kovenav.mirror

import android.content.Context
import android.media.AudioManager
import es.penlopjo.kovenav.core.ClaimPolicy
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.OtherPlaybackTracker
import es.penlopjo.kovenav.kove.AudioPlaybackMonitor
import es.penlopjo.kovenav.kove.MediaClaimController
import es.penlopjo.kovenav.kove.MediaClaimState
import es.penlopjo.kovenav.kove.QxsMediaRemote

/**
 * Anchors the playback monitor (commit 3b) and the claim controller (3c) to [MirrorService]'s
 * lifecycle, the same way the screen receiver is anchored in [MirrorScreenDoors]: registered when
 * mirroring starts, unregistered when it stops, and idempotent so a restart cannot leave two
 * callbacks running.
 *
 * The controller is the **sole writer** of the claim state ([MirrorService.claimState]); the
 * monitor only feeds it and the screen-off door only reads it. On stop the state goes back to
 * [ClaimPolicy.State.IDLE], so a restarted service starts clean and never inherits a stale
 * `YIELDED`.
 */
internal fun MirrorService.registerPlaybackMonitor() {
    if (playbackMonitor != null) return
    val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
    val controller = MediaClaimController(
        tracker = playbackTracker,
        claimState = claimState,
        // Both are read at decision time, never captured here: the rider can start AA or another
        // app while the mirror is already running, and the policy must see it on the next event.
        aaActive = { KoveState.androidAuto.value },
        // Read the live config list (the same one that feeds the callback) through the same usage
        // filter, instead of AudioManager.isMusicActive: the probe (2026-12-08) showed isMusicActive
        // lags ~2 s and answers true with zero configs, so at startup it counted our OWN silent
        // track (or a track that just stopped) as "another app" and false-yielded. Same source, same
        // filter as the callback -> controller and tracker see the same thing, no lag.
        musicActive = {
            val usages = am.activePlaybackConfigurations.map {
                it.audioAttributes?.usage ?: OtherPlaybackTracker.USAGE_UNKNOWN
            }
            playbackTracker.filteredCount(usages) > 0
        },
        onAction = { action ->
            when (action) {
                MediaClaimController.Action.CLAIM -> QxsMediaRemote.reclaim()
                MediaClaimController.Action.YIELD -> QxsMediaRemote.yield()
                MediaClaimController.Action.KEEP -> Unit
            }
        },
    )
    val monitor = AudioPlaybackMonitor(
        audioManager = am,
        handler = handler,
        controller = controller,
        debounceMillis = OtherPlaybackTracker.DEFAULT_DEBOUNCE_MS,
        stateProvider = { claimState.state },
    )
    monitor.register()
    playbackMonitor = monitor
    MediaClaimState.current = claimState
    // Startup: if another app is already playing, go straight to YIELDED instead of claiming over it.
    val start = controller.onStart()
    KoveLog.add("mando", "monitor de reproducción activo (arranque: $start)")
    // Startup false-yield safety net: if we went straight to YIELDED, post the one-shot tick that
    // evaluates the no-music streak one debounce later, so a false yield heals itself even if no
    // playback callback ever arrives (field 2026-12-09: 70 s stuck in YIELDED).
    if (start == MediaClaimController.Action.YIELD) {
        monitor.postStartupHealTick()
        monitor.postStartupStuckCheck()
    }
}

internal fun MirrorService.unregisterPlaybackMonitor() {
    val monitor = playbackMonitor
    playbackMonitor = null
    monitor?.unregister()
    claimState.state = ClaimPolicy.State.IDLE
    MediaClaimState.current = null
    if (monitor != null) KoveLog.add("mando", "monitor de reproducción parado")
}