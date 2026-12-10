package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.ClaimPolicy
import es.penlopjo.kovenav.core.OtherPlaybackTracker
import es.penlopjo.kovenav.kove.MediaClaimController
import es.penlopjo.kovenav.kove.MediaClaimState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `kove/MediaClaimController` on a fake clock — pure JVM, no device, no real time. These are the
 * five sequences the field review asked for: the own-action note in **both** directions (the yield
 * feedback loop is the one that worries it most), startup with another app already playing, a song
 * change inside the debounce, the AA override winning in every state (including leaving `YIELDED`),
 * and a restart starting clean in `IDLE`.
 *
 * The controller composes [OtherPlaybackTracker] (the debounce, injected clock) and [ClaimPolicy]
 * (the rules); this test drives both through the controller and asserts the shared
 * [MediaClaimState] plus the action the Android layer would execute.
 */
class MediaClaimControllerTest {

    private var now = 0L
    private var aa = false
    private var music = false

    private fun controller(
        debounce: Long = 1_000,
        ignore: Long = 1_000,
        claimedThreshold: Int = OtherPlaybackTracker.DEFAULT_CLAIMED_THRESHOLD,
    ): Pair<MediaClaimController, MediaClaimState> {
        val state = MediaClaimState()
        val tracker = OtherPlaybackTracker(
            now = { now },
            debounceMillis = debounce,
            ignoreWindowMillis = ignore,
            claimedThreshold = claimedThreshold,
        )
        val controller = MediaClaimController(
            tracker = tracker,
            claimState = state,
            aaActive = { aa },
            musicActive = { music },
        )
        return controller to state
    }

    @Test
    fun cleanRestartStartsInIdle() {
        // Scenario 5: a restarted MirrorService gets a fresh holder + controller and starts in IDLE,
        // never inheriting a stale YIELDED from the previous run.
        music = true
        val (first, firstState) = controller()
        first.onStart()
        assertEquals(ClaimPolicy.State.YIELDED, firstState.state)

        music = false // el servicio reiniciado, en este momento, no ve música
        val (second, secondState) = controller()
        assertEquals(ClaimPolicy.State.IDLE, secondState.state)
        assertEquals(MediaClaimController.Action.KEEP, second.onStart())
        assertEquals(ClaimPolicy.State.IDLE, secondState.state)
    }

    @Test
    fun startupWithMusicYieldsAndNeverClaimsOverIt() {
        // Scenario 2: music is already playing when the mirror starts. The controller goes straight
        // to YIELDED and the silent track is never started over it.
        music = true
        val (c, state) = controller()
        now = 0
        assertEquals(MediaClaimController.Action.YIELD, c.onStart())
        assertEquals(ClaimPolicy.State.YIELDED, state.state)

        // Spotify keeps playing. The tracker's debounce answers `false` at first; the startup guard
        // holds the YIELDED so that `false` is read as "not yet confirmed", not "music stopped".
        now = 500
        assertEquals(MediaClaimController.Action.KEEP, c.onEvent(listOf(MEDIA)))
        now = 1_500
        assertEquals(MediaClaimController.Action.KEEP, c.onEvent(listOf(MEDIA)))
        assertEquals(ClaimPolicy.State.YIELDED, state.state) // never CLAIMED, track never started

        // When the music finally stops, the debounce falls to false and the controller re-claims.
        now = 4_000
        c.onEvent(emptyList())
        now = 5_500
        assertEquals(MediaClaimController.Action.CLAIM, c.tick())
        assertEquals(ClaimPolicy.State.CLAIMED, state.state)
    }

    @Test
    fun yieldEchoDoesNotReclaimInALoop() {
        // Scenario 1 (the one that worries the review most): our own stop() fires a callback. If the
        // note only covered the start, the yield would feed back: yield -> our track stops -> the
        // count drops -> claim again. noteOwnAction on the YIELD opens the ignore window so the echo
        // cannot flip the answer.
        val (c, state) = controller()
        now = 0
        c.onStart() // IDLE, no music
        assertEquals(MediaClaimController.Action.CLAIM, c.onEvent(emptyList())) // CLAIMED, our track
        assertEquals(ClaimPolicy.State.CLAIMED, state.state)

        // Spotify starts (the ignore window from the CLAIM closed at 1000); the debounce is pending
        // from 1200 and only flips after it elapses.
        now = 1_200
        c.onEvent(listOf(MEDIA))
        now = 2_500
        assertEquals(MediaClaimController.Action.YIELD, c.tick())
        assertEquals(ClaimPolicy.State.YIELDED, state.state)

        // The YIELD stopped our own track: its release fires a callback that drops the count. The
        // ignore window (noteOwnAction at the YIELD, reopens at 2500) keeps the answer up, so there
        // is no re-claim.
        now = 2_700
        assertEquals(MediaClaimController.Action.KEEP, c.onEvent(emptyList()))
        now = 3_000
        assertEquals(MediaClaimController.Action.KEEP, c.onEvent(emptyList()))
        assertEquals(ClaimPolicy.State.YIELDED, state.state) // still YIELDED, no loop
    }

    @Test
    fun claimEchoDoesNotFalseYield() {
        // Scenario 1, other direction: our own start() fires a callback (our track briefly listed).
        // noteOwnAction on the CLAIM opens the ignore window so that echo cannot look like "another
        // app" and false-yield right after we claimed.
        val (c, state) = controller()
        now = 0
        c.onStart()
        assertEquals(MediaClaimController.Action.CLAIM, c.onEvent(emptyList())) // CLAIMED
        // Echo of our own start: our track appears in the list within the ignore window.
        now = 300
        assertEquals(MediaClaimController.Action.KEEP, c.onEvent(listOf(MEDIA)))
        now = 600
        assertEquals(MediaClaimController.Action.KEEP, c.onEvent(listOf(MEDIA)))
        assertEquals(ClaimPolicy.State.CLAIMED, state.state) // no false YIELD
    }

    @Test
    fun songChangeInsideDebounceDoesNotOscillate() {
        // Scenario 3: Spotify changes song. Count 1 -> 0 for an instant -> 1. Inside the debounce the
        // controller must not flip back to CLAIMED nor oscillate.
        val (c, state) = controller()
        now = 0
        c.onStart()
        c.onEvent(emptyList()) // CLAIMED, our track
        now = 1_200
        c.onEvent(listOf(MEDIA)) // Spotify starts
        now = 2_500
        assertEquals(MediaClaimController.Action.YIELD, c.tick()) // YIELDED
        assertEquals(ClaimPolicy.State.YIELDED, state.state)

        // Past the ignore window (2500+1000=3500) the song change lands: track A ends, track B starts
        // 100 ms later. Both inside the debounce: no CLAIM, no oscillation.
        now = 3_600
        assertEquals(MediaClaimController.Action.KEEP, c.onEvent(emptyList()))
        now = 3_700
        assertEquals(MediaClaimController.Action.KEEP, c.onEvent(listOf(MEDIA)))
        now = 6_000
        assertEquals(MediaClaimController.Action.KEEP, c.tick())
        assertEquals(ClaimPolicy.State.YIELDED, state.state) // stays YIELDED, no CLAIM, no oscillation
    }

    @Test
    fun aaWinsInEveryStateIncludingLeavingYielded() {
        // Scenario 4: AA wins in any state, also leaving YIELDED. With AA live the action is CLAIM
        // (track + state restored); when AA ends the normal policy resumes.
        val (c, state) = controller()
        now = 0
        c.onStart()
        c.onEvent(emptyList()) // CLAIMED
        now = 1_200
        c.onEvent(listOf(MEDIA)) // Spotify starts
        now = 2_500
        assertEquals(MediaClaimController.Action.YIELD, c.tick()) // YIELDED
        assertEquals(ClaimPolicy.State.YIELDED, state.state)

        // AA starts while YIELDED: the override claims immediately (no debounce wait).
        aa = true
        now = 2_600
        assertEquals(MediaClaimController.Action.CLAIM, c.onEvent(listOf(MEDIA)))
        assertEquals(ClaimPolicy.State.CLAIMED, state.state)

        // AA keeps winning while the music plays (gearhead audio is "other", AA overrides).
        now = 5_000
        assertEquals(MediaClaimController.Action.CLAIM, c.onEvent(listOf(MEDIA)))
        assertEquals(ClaimPolicy.State.CLAIMED, state.state)

        // AA ends: normal policy resumes. Music still playing -> YIELD again after the debounce.
        aa = false
        now = 6_500
        assertEquals(MediaClaimController.Action.YIELD, c.tick())
        assertEquals(ClaimPolicy.State.YIELDED, state.state)
    }

    @Test
    fun actionExecutorIsCalledOnlyOnTransitions() {
        // onAction fires on CLAIM and YIELD, never on KEEP. Count the calls.
        val state = MediaClaimState()
        val tracker = OtherPlaybackTracker(now = { now }, ignoreWindowMillis = 1_000)
        val calls = mutableListOf<MediaClaimController.Action>()
        val c = MediaClaimController(tracker, state, onAction = { calls.add(it) })
        now = 0
        assertEquals(MediaClaimController.Action.KEEP, c.onStart()) // no music: KEEP, no call
        assertEquals(MediaClaimController.Action.CLAIM, c.onEvent(emptyList())) // CLAIMED -> CLAIM
        now = 1_200
        assertEquals(MediaClaimController.Action.KEEP, c.onEvent(listOf(MEDIA))) // debounce pending
        now = 2_800
        assertEquals(MediaClaimController.Action.YIELD, c.tick()) // debounce elapsed -> YIELD
        assertEquals(
            listOf(MediaClaimController.Action.CLAIM, MediaClaimController.Action.YIELD),
            calls,
        )
        assertEquals(ClaimPolicy.State.YIELDED, state.state)
    }

    @Test
    fun reentrantCallFromActionIsAbsorbedByTheIgnoreWindow() {
        // The executor must not reenter, but the note opened before onAction makes a stray reentrant
        // call harmless: the ignore window absorbs it, so the state stays at the transition target.
        val state = MediaClaimState()
        val tracker = OtherPlaybackTracker(now = { now }, ignoreWindowMillis = 2_000)
        lateinit var c: MediaClaimController
        var reentered = false
        c = MediaClaimController(
            tracker = tracker,
            claimState = state,
            onAction = {
                if (!reentered) {
                    reentered = true
                    c.onEvent(listOf(MEDIA)) // a naive executor reentering the controller
                }
            },
        )
        now = 0
        c.onStart() // IDLE, no music
        assertEquals(MediaClaimController.Action.CLAIM, c.onEvent(emptyList())) // CLAIMED -> CLAIM
        // The reentrant onEvent([MEDIA]) fell inside the ignore window (noteOwnAction ran first):
        // it answered `settled = false` and the policy stayed at CLAIMED. No oscillation, no loop.
        assertEquals(ClaimPolicy.State.CLAIMED, state.state)
        assertTrue(reentered)
    }

    @Test
    fun startupFalseYieldSelfHealsAfterDebounceWithoutAnyMusic() {
        // Field 2026-12-09 (bench): the mirror started with `musicActive` true because of its OWN
        // silent track (armed seconds earlier by QxsMediaRemote.start), not another app. The
        // controller went straight to YIELDED + armed the startup guard, then stayed YIELDED for
        // 70 s because the guard only released on `other=true` and no real music ever confirmed.
        // The fix: the no-music streak releases the guard after one debounce, so the false yield
        // heals itself with a normal CLAIM (noteOwnAction included). The monitor posts the tick;
        // here the test plays its part by calling tick() one debounce after the start.
        music = true
        val (c, state) = controller(debounce = 1_000)
        now = 0
        assertEquals(MediaClaimController.Action.YIELD, c.onStart())
        assertEquals(ClaimPolicy.State.YIELDED, state.state)
        // No music events at all between the start and the tick.
        now = 1_000
        assertEquals(MediaClaimController.Action.CLAIM, c.tick())
        assertEquals(ClaimPolicy.State.CLAIMED, state.state)
    }

    @Test
    fun realMusicBeforeTheDebounceKeepsTheStartupYield() {
        // The inverse: real music appears before the no-music streak can elapse. The streak resets
        // on the music event, the guard stays armed, and the controller keeps YIELDED (it must not
        // claim over the music that just started). Only after the music stops does it re-claim.
        music = true
        val (c, state) = controller(debounce = 1_000)
        now = 0
        assertEquals(MediaClaimController.Action.YIELD, c.onStart())
        // Real music lands inside the debounce window: the streak resets, the guard holds.
        now = 500
        assertEquals(MediaClaimController.Action.KEEP, c.onEvent(listOf(MEDIA)))
        now = 1_000
        assertEquals(MediaClaimController.Action.KEEP, c.tick())
        assertEquals(ClaimPolicy.State.YIELDED, state.state)
    }

    private companion object {
        const val MEDIA = 1
    }
}