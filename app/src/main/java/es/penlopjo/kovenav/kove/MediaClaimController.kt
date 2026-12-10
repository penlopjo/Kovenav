package es.penlopjo.kovenav.kove

import es.penlopjo.kovenav.core.ClaimPolicy
import es.penlopjo.kovenav.core.OtherPlaybackTracker

/**
 * The brain of the media-button claim (commit 3c). Pure state machine: no Android and no clock of
 * its own — [OtherPlaybackTracker] owns the debounce (injected clock) and [ClaimPolicy] owns the
 * rules. The controller reads the debounced "is another app playing?" answer, asks the policy what
 * to do, transitions the shared [MediaClaimState] and reports the action the Android layer must
 * execute (start / stop the silent track, claim / release the session).
 *
 * It is the **sole writer** of the claim state: the playback monitor only reads it and the screen-off
 * door only reads it. Every transition through [apply] calls [OtherPlaybackTracker.noteOwnAction],
 * because our own start()/stop() also fire playback callbacks — without the ignore window a YIELD
 * would feed back into a re-claim (yield -> our track stops -> the count drops -> claim again -> …),
 * the loop the field review warned about. The note covers **both** directions: the CLAIM's start and
 * the YIELD's stop.
 *
 * **Startup with music already playing** (field requirement): if another app is playing when the
 * mirror starts, the controller goes straight to [ClaimPolicy.State.YIELDED] and the silent track is
 * never started over it ([musicActive] is `AudioManager.isMusicActive`, read before the track is
 * armed). The tracker's debounce starts at `settled = false`, so the very first playback event answers
 * `other = false` even while the music is playing; taking that at face value would CLAIM and start the
 * track for one debounce window. The [awaitingSettle] guard holds the YIELDED until the tracker either
 * confirms the music (`other = true`), reports it gone, or — the self-heal for a **false** startup
 * yield — sees no music at all for a full debounce ([OtherPlaybackTracker.noMusicHeldForDebounce],
 * seeded by [OtherPlaybackTracker.noteWaitingForMusic] at the start). Field 2026-12-09 (bench):
 * `musicActive` was true because of our OWN silent track, and without the streak the controller sat
 * in YIELDED for 70 s because no real music ever confirmed. AA still wins during the guard: an
 * `aaActive` event claims immediately, as everywhere else.
 *
 * **The executor** — `onAction` runs after every transition (CLAIM / YIELD), never on KEEP, and only
 * after the new state is written and the ignore window opened, so the playback callbacks our own
 * start()/stop() trigger are already covered when the executor acts. It runs on the main looper and
 * must not call back into `onEvent`/`tick` synchronously; the ignore window makes a stray reentrant
 * call harmless.
 */
class MediaClaimController(
    private val tracker: OtherPlaybackTracker,
    private val claimState: MediaClaimState,
    private val aaActive: () -> Boolean = { false },
    private val musicActive: () -> Boolean = { false },
    private val onAction: (Action) -> Unit = {},
) {

    /** What the Android layer must execute after [onStart]/[onEvent]/[tick]. */
    enum class Action { CLAIM, YIELD, KEEP }

    /** True during the startup-with-music transient, before the tracker has confirmed the music. */
    private var awaitingSettle = false

    /** The current claim state (read from the shared holder, written only by this controller). */
    val state: ClaimPolicy.State get() = claimState.state

    /** How many of [usages] pass the usage filter — a pure read the monitor logs per callback. */
    fun filteredCount(usages: List<Int>): Int = tracker.filteredCount(usages)

    /**
     * Startup. Music already playing -> [Action.YIELD]: the state goes to
     * [ClaimPolicy.State.YIELDED] and the silent track is not armed. AA live -> [Action.CLAIM].
     * Otherwise stay [ClaimPolicy.State.IDLE] and let the first playback event decide.
     */
    fun onStart(): Action {
        if (aaActive()) return apply(ClaimPolicy.Decision.CLAIM)
        if (musicActive()) {
            claimState.state = ClaimPolicy.State.YIELDED
            awaitingSettle = true
            // Start the no-music streak now so the debounce is measured from this moment: if no real
            // music confirms within one debounce the guard releases and we re-claim (the startup
            // yield was a false positive -- our own silent track, field 2026-12-09).
            tracker.noteWaitingForMusic()
            // No noteOwnAction here: the startup yield never armed our track, so there is no own
            // start/stop echo to ignore, and opening the window would only delay the music
            // confirmation the awaitingSettle guard waits for.
            onAction(Action.YIELD)
            return Action.YIELD
        }
        return Action.KEEP
    }

    /** One playback callback (the raw `usage` list of every live config). Returns the action. */
    fun onEvent(usages: List<Int>): Action = decideAndApply(tracker.onEvent(usages, claimState.state))

    /** Re-evaluates the debounce without a new event (e.g. a `postDelayed` after the last one). */
    fun tick(): Action = decideAndApply(tracker.tick(claimState.state))

    private fun decideAndApply(other: Boolean): Action {
        // Startup-with-music transient: the tracker answers `false` until it settles, so a `false`
        // here means "not yet confirmed", not "the music stopped". Hold the YIELDED; drop the guard
        // once the music is confirmed. AA overrides and claims immediately, guard or no guard.
        if (awaitingSettle && !aaActive()) {
            // Release the guard when the music is confirmed (`other`) OR when no music has been seen
            // for a full debounce (the no-music streak): the latter heals a startup false-yield. On
            // release we fall through to the policy -- with no music, decide(YIELDED, false) is CLAIM.
            if (other || tracker.noMusicHeldForDebounce) {
                awaitingSettle = false
            } else {
                return Action.KEEP
            }
        }
        awaitingSettle = false
        return apply(ClaimPolicy.decide(claimState.state, ClaimPolicy.Context(aaActive(), other)))
    }

    private fun apply(decision: ClaimPolicy.Decision): Action {
        val action = when (decision) {
            ClaimPolicy.Decision.CLAIM -> {
                claimState.state = ClaimPolicy.State.CLAIMED
                tracker.noteOwnAction() // our start()/reclaim() fires a callback: ignore the echo
                Action.CLAIM
            }
            ClaimPolicy.Decision.YIELD -> {
                claimState.state = ClaimPolicy.State.YIELDED
                tracker.noteOwnAction() // our stop() fires a callback: ignore the echo
                Action.YIELD
            }
            ClaimPolicy.Decision.KEEP -> Action.KEEP
        }
        // Only transitions notify the executor, and only after the state is written and the ignore
        // window is open, so the callbacks our own start()/stop() trigger are already covered.
        if (action != Action.KEEP) onAction(action)
        return action
    }
}