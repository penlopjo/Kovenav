package es.penlopjo.kovenav.mirror

import android.content.Context
import android.media.AudioManager
import es.penlopjo.kovenav.core.ClaimPolicy
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.kove.AudioPlaybackMonitor
import es.penlopjo.kovenav.kove.MediaClaimState

/**
 * Anchors the playback monitor (commit 3b) to [MirrorService]'s lifecycle, the same way the screen
 * receiver is anchored in [MirrorScreenDoors]: registered when mirroring starts, unregistered when
 * it stops, and idempotent so a restart cannot leave two callbacks running.
 *
 * The monitor only informs. The claim state ([MirrorService.claimState]) is written only by the
 * controller (3c); on stop it goes back to [ClaimPolicy.State.IDLE], so a restarted service starts
 * clean and never inherits a stale `YIELDED`.
 */
internal fun MirrorService.registerPlaybackMonitor() {
    if (playbackMonitor != null) return
    val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
    val monitor = AudioPlaybackMonitor(
        audioManager = am,
        handler = handler,
        tracker = playbackTracker,
        stateProvider = { claimState.state },
    )
    monitor.register()
    playbackMonitor = monitor
    MediaClaimState.current = claimState
    KoveLog.add("mando", "monitor de reproducción activo")
}

internal fun MirrorService.unregisterPlaybackMonitor() {
    val monitor = playbackMonitor
    playbackMonitor = null
    monitor?.unregister()
    claimState.state = ClaimPolicy.State.IDLE
    MediaClaimState.current = null
    if (monitor != null) KoveLog.add("mando", "monitor de reproducción parado")
}