package es.penlopjo.kovenav.kove

/**
 * The SCREEN_OFF re-claim decision as a pure rule (hard rule 3: a state rule never lives in a
 * receiver). [es.penlopjo.kovenav.mirror.MirrorScreenDoors] reads the persisted flag and the claim
 * state at the moment it decides, and this turns the two booleans into the single outcome it logs.
 *
 * Three outcomes, four input combinations. **Precedence: the flag wins over YIELDED** -- with the
 * switch off and a yield live at once the answer is [SKIP_FLAG_OFF], the most basic cause, and the
 * one the rider should read in the log.
 *
 * **A small race, accepted and logged.** The claim state is read when the screen goes off, not when
 * the music changes. If another app has just paused and the debounce has not elapsed, the state is
 * still yielded and the door skips the re-claim; that is correct, because the controller reclaims by
 * itself when the debounce elapses. The other way round, if another app starts just before the screen
 * goes off, the door re-claims and the controller yields a few seconds later: a brief flicker,
 * acceptable, and the log shows both doors acting.
 *
 * Field evidence 2026-12-09 (bench): six `pantalla apagada: sesión re-clamada` lines while YIELDED,
 * each rearming the silent track and stealing the session back from the app that was really playing.
 */
object ScreenOffReclaimRules {
    /** What the screen-off door does with the media buttons. */
    enum class Outcome {
        /** The flag is on and nothing was yielded: re-claim the buttons. */
        RECLAIM,

        /** The persisted switch is off: never re-claim, whatever the claim state. */
        SKIP_FLAG_OFF,

        /** Another app is playing: leave it the buttons, do not steal them back. */
        SKIP_YIELDED,
    }

    fun decide(flagEnabled: Boolean, yielded: Boolean): Outcome = when {
        !flagEnabled -> Outcome.SKIP_FLAG_OFF
        yielded -> Outcome.SKIP_YIELDED
        else -> Outcome.RECLAIM
    }
}