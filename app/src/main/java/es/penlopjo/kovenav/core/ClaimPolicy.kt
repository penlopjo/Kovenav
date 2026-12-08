package es.penlopjo.kovenav.core

/**
 * The rules for who owns the media buttons (the QXS-001 remote's ▶/◀/●/▲/▼).
 *
 * The remote's keys only reach KoveNav when MIUI picks KoveNav's media session as the
 * "Media button session". Measured in the field (2026-12-08, `teclas-pantalla-apagada`):
 * with the screen off MIUI sent the media keys to the "last known PendingIntent" (which was
 * YouTube's), and KoveNav's session — active, PLAYING, with an explicit receiver — was left
 * out. The fix that worked: a silent `AudioTrack` (`USAGE_MEDIA`, real volume 0) makes the
 * session eligible, and MIUI then hands the buttons to KoveNav (`Media button session is
 * es.penlopjo.kovenav/...`, `Last MediaButtonReceiver` = `QxsButtonReceiver`). Six screen-off
 * keys in, six arrived, none lost.
 *
 * These rules decide when KoveNav keeps the buttons and when it gives them up:
 *
 * - **AA override** — while a standalone Android Auto session is active, always `CLAIM`.
 *   gearhead plays audio on the phone (nav guidance, music through AA) and the playback
 *   callback would see it as "another playback"; if the policy yielded, MIUI would hand the
 *   buttons to gearhead and the keys would stop reaching KoveNav's AA input channel (the
 *   routing that already exists, canal 1 / evento `0x8001`). The override keeps KoveNav the
 *   owner. AA is experimental and off by default, but being off only hides the failure: the
 *   moment someone turns it on, the silent yield would break the remote with no visible error.
 * - **CLAIMED + another media playback** → `YIELD`: the rider is listening to something
 *   (Spotify) and the remote's keys belong to that app.
 * - **YIELDED + no other playback** → `CLAIM`: the music stopped and KoveNav takes the
 *   buttons back. The controller adds a 1-2 s debounce so a playlist does not oscillate.
 *
 * `otherMediaPlaying` arrives **already filtered by `usage`** (the controller/monitor does
 * that): only `USAGE_MEDIA` / `USAGE_GAME` / `USAGE_UNKNOWN` count; `NAVIGATION_GUIDANCE`,
 * `VOICE_COMMUNICATION`, `ASSISTANCE_SONIFICATION` and `NOTIFICATION*` are ignored, so a Maps
 * voice turn does not trigger a false yield. **That filter is pending verification**: it is not
 * guaranteed that MIUI delivers real `audioAttributes` for other apps' playbacks on every Android
 * version. Probe that the attributes arrive with real values before trusting the filter; if they
 * arrive empty, the policy falls back to `aaActive` alone.
 *
 * The MIUI "re-affirm" hypothesis — if gearhead starts a playback **after** the silent track, MIUI
 * ("the last one to start playing wins") may take the session even while CLAIMED, and the fix would
 * be to restart the silent track rather than to yield — is **not** modelled here: it is a controller
 * action that waits for an empirical MIUI test. The pure policy only answers `CLAIM`.
 */
object ClaimPolicy {

    /** Where the controller stands. */
    enum class State { IDLE, CLAIMED, YIELDED }

    /** What the controller should do about it. */
    enum class Decision {
        /** Take or keep the buttons: claim/re-claim the session and run the silent track. */
        CLAIM,

        /** Hand the buttons over: stop the silent track, `STATE_PAUSED`, release the claim. */
        YIELD,

        /** Do nothing: the state already matches the context. */
        KEEP,
    }

    /** The pure inputs. [otherMediaPlaying] is already `usage`-filtered by the caller. */
    data class Context(
        /** A standalone Android Auto session is live. */
        val aaActive: Boolean,
        /** Another app is playing media-type audio (after the `usage` filter). */
        val otherMediaPlaying: Boolean,
    )

    /** The decision for [state] under [ctx]. Pure: no Android, no clock, testable on the JVM. */
    fun decide(state: State, ctx: Context): Decision {
        // AA override: while an AA session is live, always claim, whatever else is playing.
        if (ctx.aaActive) return Decision.CLAIM
        return when (state) {
            State.IDLE -> Decision.CLAIM
            State.CLAIMED -> if (ctx.otherMediaPlaying) Decision.YIELD else Decision.KEEP
            State.YIELDED -> if (ctx.otherMediaPlaying) Decision.KEEP else Decision.CLAIM
        }
    }
}