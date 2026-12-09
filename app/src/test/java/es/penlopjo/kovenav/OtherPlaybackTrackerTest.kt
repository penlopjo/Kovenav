package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.ClaimPolicy
import es.penlopjo.kovenav.core.OtherPlaybackTracker
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `core/OtherPlaybackTracker` on a fake clock — pure JVM, no device, no real time. These are the
 * sequences the field review asked for: the triple callback firing, a notification next to our own
 * track, a track hand-off inside the debounce, and the two risks (the own-release feedback loop and
 * the count threshold as a parameter, not a fixed number).
 *
 * Usage ints mirror `android.media.AudioAttributes` (android-37): the counted ones are
 * UNKNOWN=0 / MEDIA=1 / GAME=14; the ignored ones below are the noise the filter must drop.
 */
class OtherPlaybackTrackerTest {

    private var now = 0L

    private fun tracker(
        debounce: Long = 1_000,
        ignore: Long = 1_000,
        claimedThreshold: Int = OtherPlaybackTracker.DEFAULT_CLAIMED_THRESHOLD,
    ) = OtherPlaybackTracker(
        now = { now },
        debounceMillis = debounce,
        ignoreWindowMillis = ignore,
        claimedThreshold = claimedThreshold,
    )

    private val claimed = ClaimPolicy.State.CLAIMED
    private val yielded = ClaimPolicy.State.YIELDED

    @Test
    fun noPlaybackIsNotOther() {
        val t = tracker()
        now = 0
        assertFalse(t.onEvent(emptyList(), claimed))
        now = 5_000
        assertFalse(t.tick(claimed))
    }

    @Test
    fun notificationIsFilteredButAMediaBesideItCounts() {
        val t = tracker() // default threshold is now 1 (field check 2026-12-09: our own track is NOT listed)
        now = 0
        // A notification sound alone is filtered out (count 0) — it never becomes "another app".
        assertFalse(t.onEvent(listOf(NOTIFICATION), claimed))
        now = 5_000
        assertFalse("la notificación sola no es otra reproducción", t.tick(claimed))
        // Field reality: our own silent track drops out of the callback (clientVolume muted), so a
        // single real media config IS another app at threshold 1. The notification beside it is still
        // filtered (count stays 1); the media is what flips the answer.
        now = 10_000
        t.onEvent(listOf(MEDIA, NOTIFICATION), claimed)
        now = 11_000
        assertTrue("un solo media cuenta; la notificación se filtra", t.tick(claimed))
    }

    @Test
    fun navigationAndSonificationAreIgnored() {
        val t = tracker()
        now = 0
        // A Maps voice turn (navigation guidance) + a sonification + voice communication: none count.
        assertFalse(t.onEvent(listOf(NAVIGATION, SONIFICATION, VOICE_COMM), claimed))
        now = 5_000
        assertFalse(t.tick(claimed))
    }

    @Test
    fun gameAndUnknownAreCounted() {
        val tg = tracker(claimedThreshold = 1)
        now = 0
        tg.onEvent(listOf(GAME), claimed)
        now = 1_000
        assertTrue("USAGE_GAME cuenta", tg.tick(claimed))

        val tu = tracker(claimedThreshold = 1)
        now = 0
        tu.onEvent(listOf(UNKNOWN), claimed)
        now = 1_000
        assertTrue("USAGE_UNKNOWN cuenta", tu.tick(claimed))
    }

    @Test
    fun trackHandoffInsideDebounceDoesNotOscillate() {
        val t = tracker()
        // Another app is playing and the answer has settled to true.
        now = 0
        t.onEvent(listOf(MEDIA, MEDIA), claimed)
        now = 1_000
        assertTrue(t.tick(claimed))
        // Track A ends (count 0) and track B starts 100 ms later, both inside the debounce window.
        now = 1_100
        assertTrue("el hueco no apaga la reproducción", t.onEvent(emptyList(), claimed))
        now = 1_200
        assertTrue(t.onEvent(listOf(MEDIA, MEDIA), claimed))
        now = 5_000
        assertTrue("no debe oscilar durante el debounce", t.tick(claimed))
    }

    @Test
    fun tripleFiringIsASingleAnswerChange() {
        val t = tracker()
        now = 0
        // MIUI fires the callback three times in a row for the same change.
        assertFalse(t.onEvent(listOf(MEDIA, MEDIA), claimed))
        assertFalse(t.onEvent(listOf(MEDIA, MEDIA), claimed))
        assertFalse(t.onEvent(listOf(MEDIA, MEDIA), claimed))
        now = 1_000
        assertTrue("un único cambio tras el debounce", t.tick(claimed))
        assertTrue(t.tick(claimed))
    }

    @Test
    fun debounceHoldsTheFlipUntilTheWindowElapses() {
        val t = tracker()
        now = 0
        t.onEvent(listOf(MEDIA, MEDIA), claimed)
        now = 999
        assertFalse(t.tick(claimed))
        now = 1_000
        assertTrue(t.tick(claimed))
    }

    @Test
    fun claimedThresholdIsAParameter() {
        // Threshold 2 (our own track IS listed): a single config is ours, not "another".
        val t2 = tracker(claimedThreshold = 2)
        now = 0
        t2.onEvent(listOf(MEDIA), claimed)
        now = 5_000
        assertFalse(t2.tick(claimed))
        // Threshold 1 (our own track is NOT listed — confirmed by the 2026-12-09 field check, and
        // now the default): a single config is another app, so it must trigger. This is why the
        // threshold is a parameter.
        val t1 = tracker(claimedThreshold = 1)
        now = 0
        t1.onEvent(listOf(MEDIA), claimed)
        now = 5_000
        assertTrue(t1.tick(claimed))
    }

    @Test
    fun yieldedThresholdIsOneRegardlessOfClaimedThreshold() {
        val t = tracker(claimedThreshold = 2)
        now = 0
        // In YIELDED our own track is stopped, so a single config is "another app".
        t.onEvent(listOf(MEDIA), yielded)
        now = 1_000
        assertTrue(t.tick(yielded))
    }

    @Test
    fun ownActionIgnoreWindowCoversTheRelease() {
        val t = tracker(debounce = 1_000, ignore = 1_000)
        // Another app is playing; the answer has settled to true (the controller would YIELD here).
        now = 0
        t.onEvent(listOf(MEDIA, MEDIA), claimed)
        now = 1_000
        assertTrue(t.tick(claimed))
        // The controller yields and stops its own track: noteOwnAction opens the ignore window.
        t.noteOwnAction()
        // The release of our own track fires callbacks that drop the count. They must be ignored,
        // otherwise the answer would fall to false and the controller would re-claim in a loop.
        now = 1_200
        assertTrue("el release propio se ignora", t.onEvent(emptyList(), claimed))
        now = 1_500
        assertTrue(t.onEvent(emptyList(), claimed))
        // Past the ignore window the drop is real again, but the debounce still holds it briefly.
        now = 2_500
        assertTrue(t.onEvent(emptyList(), claimed))
        now = 4_000
        assertFalse("tras la ventana y el debounce cae a false", t.tick(claimed))
    }

    @Test
    fun noMusicStreakHealsTheStartupGuardAfterTheDebounce() {
        // Field 2026-12-09: a false startup yield (our own track) must release the guard after one
        // debounce of no music. noteWaitingForMusic seeds the streak at the start; the signal is
        // false before the debounce elapses and true once it has, with no music event in between.
        val t = tracker(debounce = 1_000)
        now = 0
        t.noteWaitingForMusic()
        assertFalse(t.noMusicHeldForDebounce)
        now = 999
        assertFalse("aún no ha vencido el debounce", t.noMusicHeldForDebounce)
        now = 1_000
        assertTrue("un debounce sin música suelta la guarda", t.noMusicHeldForDebounce)
    }

    @Test
    fun musicResetsTheNoMusicStreak() {
        // Any event carrying music breaks the streak, so a REAL startup yield (Spotify playing) does
        // not self-heal into a false CLAIM. The signal only completes after a fresh full debounce.
        val t = tracker(debounce = 1_000)
        now = 0
        t.noteWaitingForMusic()
        now = 500
        t.onEvent(listOf(MEDIA), yielded) // real music appears inside the window
        assertFalse("la música rompe la racha", t.noMusicHeldForDebounce)
        now = 1_400
        t.onEvent(listOf(MEDIA), yielded)
        assertFalse(t.noMusicHeldForDebounce)
        // The music stops and a fresh debounce of silence elapses: the streak completes.
        now = 1_500
        t.onEvent(emptyList(), yielded)
        assertFalse(t.noMusicHeldForDebounce)
        now = 2_600
        assertTrue(t.noMusicHeldForDebounce)
    }

    private companion object {
        const val UNKNOWN = 0
        const val MEDIA = 1
        const val GAME = 14
        const val NOTIFICATION = 5
        const val SONIFICATION = 13
        const val NAVIGATION = 12
        const val VOICE_COMM = 2
    }
}