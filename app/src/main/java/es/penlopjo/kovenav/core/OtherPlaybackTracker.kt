package es.penlopjo.kovenav.core

/**
 * Detects "another app is playing media-type audio" from the raw playback-configuration list
 * that `AudioManager.registerAudioPlaybackCallback` delivers. Pure logic, no Android: the
 * monitor (commit 3b) pulls the `usage` int out of each `AudioPlaybackConfiguration` and feeds
 * [onEvent]; this class filters by usage, counts, debounces and applies the own-action ignore
 * window, and answers the debounced "is another playback live?" that [ClaimPolicy] consumes.
 *
 * **Usage filter** — only these count as "media the rider would want the remote for":
 * [USAGE_UNKNOWN] (0), [USAGE_MEDIA] (1) and [USAGE_GAME] (14). Ignored: voice communication,
 * alarm, every `NOTIFICATION*`, accessibility, navigation guidance and assistance sonification,
 * so a Maps voice turn or a notification sound never triggers a yield. Constants mirror
 * `android.media.AudioAttributes` (verified against the android-37 jar).
 *
 * **Count threshold** — the field check (2026-12-09, tanzanite/MIUI, Android 16) showed our own
 * silent track is *not* listed by the playback callback in steady state: it shows up once at start
 * (`crudo=1 filtrado=1`) and drops out the moment it is `clientVolume`-muted (`crudo=0`), while
 * `dumpsys audio` keeps it `state:started` for minutes. So a single media config *is* another app:
 * CLAIMED needs `>= [claimedThreshold]` (default **1**). The threshold stays a constructor parameter
 * because a device that *does* list our own track would need 2 (at 1 it would yield/claim-loop); the
 * value is a per-model decision. YIELDED always uses 1, since our own track is stopped there.
 *
 * **Debounce** — the answer only flips once the raw value has held for [debounceMillis], so a
 * track that ends and another that starts inside the window does not oscillate the remote.
 *
 * **Ignore window** — our own `start()`/`stop()`/`release()` also fire callbacks. [noteOwnAction]
 * opens an [ignoreWindowMillis] window during which events are dropped, so yielding cannot feed
 * back into a re-claim (the loop the field review warned about: yield -> our track stops -> the
 * count changes -> claim again -> ...). The controller must call [noteOwnAction] right after every
 * own start/stop/release, including the YIELD release.
 *
 * The controller drives time: it calls [onEvent] on every callback and [tick] when it wants the
 * debounce to be re-evaluated without a new event (e.g. a `postDelayed` after the last event), so
 * the final "other playback stopped" flip still lands. The clock is injected for the JVM tests.
 *
 * **No-music streak** — separately from the debounce settle, the tracker remembers how long the
 * filtered count has stayed *below* the threshold continuously ([noMusicSince]). [noteWaitingForMusic]
 * starts the streak at a given moment and [noMusicHeldForDebounce] reports whether it has lasted a
 * full [debounceMillis]. The startup guard in `MediaClaimController` uses it to heal a **false
 * yield**: field 2026-12-09 (bench) showed `onStart` saw `musicActive` true because of our OWN
 * silent track, yielded, and then stayed `YIELDED` for 70 s because the guard only released on
 * `other=true` and no real music ever confirmed. With the streak the guard releases after one
 * debounce of no music and re-claims. Any event with music resets the streak.
 */
class OtherPlaybackTracker(
    private val now: () -> Long,
    private val debounceMillis: Long = DEFAULT_DEBOUNCE_MS,
    private val ignoreWindowMillis: Long = DEFAULT_IGNORE_MS,
    private val claimedThreshold: Int = DEFAULT_CLAIMED_THRESHOLD,
) {

    private var lastUsages: List<Int> = emptyList()
    private var settled = false
    private var pendingValue = false
    private var pendingSince = 0L
    private var lastActionAt: Long? = null
    private var noMusicSince: Long? = null

    /** Marks an own start/stop/release so the callbacks it triggers are ignored. */
    fun noteOwnAction() {
        lastActionAt = now()
    }

    /**
     * Starts (or restarts) the "no music seen" streak at the current time. The startup guard in
     * `MediaClaimController` calls this when it yields at startup and waits for music confirmation,
     * so the debounce is measured from that moment and not from the first callback: a startup with
     * no callback at all would otherwise never complete the streak and stay `YIELDED` forever.
     */
    fun noteWaitingForMusic() {
        noMusicSince = now()
    }

    /**
     * True when no media playback (filtered count below the threshold) has been seen continuously
     * for a full [debounceMillis]. Any event carrying music resets it. Read by the startup guard to
     * release itself when the startup yield was a false positive and no real music shows up.
     */
    val noMusicHeldForDebounce: Boolean
        get() {
            val s = noMusicSince ?: return false
            return now() - s >= debounceMillis
        }

    /** Feeds one callback event (the `usage` of every live playback config). */
    fun onEvent(usages: List<Int>, state: ClaimPolicy.State): Boolean {
        lastUsages = usages
        return evaluate(state)
    }

    /** Re-evaluates the debounce at the current time, without a new event. */
    fun tick(state: ClaimPolicy.State): Boolean = evaluate(state)

    /** How many of [usages] pass the usage filter — the ones that count as "media". */
    fun filteredCount(usages: List<Int>): Int = usages.count { it in COUNTED }

    private fun evaluate(state: ClaimPolicy.State): Boolean {
        val t = now()
        val last = lastActionAt
        if (last != null && t - last < ignoreWindowMillis) return settled
        val count = filteredCount(lastUsages)
        val raw = count >= threshold(state)
        // Keep the no-music streak for the startup guard: music breaks it, no-music starts it.
        if (raw) {
            noMusicSince = null
        } else if (noMusicSince == null) {
            noMusicSince = t
        }
        if (raw == settled) {
            pendingValue = raw
            pendingSince = t
        } else {
            if (pendingValue != raw) {
                pendingValue = raw
                pendingSince = t
            }
            if (t - pendingSince >= debounceMillis) {
                settled = raw
                pendingValue = raw
            }
        }
        return settled
    }

    private fun threshold(state: ClaimPolicy.State): Int =
        if (state == ClaimPolicy.State.CLAIMED) claimedThreshold else YIELDED_THRESHOLD

    companion object {
        // Mirror of android.media.AudioAttributes, verified against the android-37 jar.
        const val USAGE_UNKNOWN = 0
        const val USAGE_MEDIA = 1
        const val USAGE_GAME = 14

        const val DEFAULT_DEBOUNCE_MS = 1_500L
        const val DEFAULT_IGNORE_MS = 2_000L

        /**
         * CLAIMED count threshold. Default 1: the 2026-12-09 field check showed MIUI does NOT list our
         * own silent track in steady state (it drops out once clientVolume-muted), so a single media
         * config is another app. A device that DOES list our own track would need 2 (at 1 it would
         * yield/claim-loop), which is why this stays a parameter and not a hard-coded rule.
         */
        const val DEFAULT_CLAIMED_THRESHOLD = 1

        private const val YIELDED_THRESHOLD = 1
        private val COUNTED = setOf(USAGE_UNKNOWN, USAGE_MEDIA, USAGE_GAME)
    }
}