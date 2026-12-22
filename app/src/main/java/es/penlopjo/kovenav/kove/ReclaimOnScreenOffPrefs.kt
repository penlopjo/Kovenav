package es.penlopjo.kovenav.kove

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager

/**
 * Persistence of the screen-off re-claim switch. The default is ON.
 *
 * Why it exists: MIUI can drop a media session's key ownership while the screen sleeps, so the
 * QXS-001 keys fall back to the "last known PendingIntent" (field evidence
 * `tmp/field/2026-12-08-teclas-pantalla-apagada/`). Re-claiming the session the moment the screen
 * goes off takes the buttons back before the rider presses a key. The silent track alone makes the
 * session eligible; this re-asserts ownership on every sleep.
 *
 * The rider can turn it off from settings if a phone misbehaves, without recompiling. Note: until
 * the `YIELDED` state lands (commit 3), this re-claim is unconditional and will take the keys from
 * any app that is playing; the two commits are integrated together for that reason.
 */
object ReclaimOnScreenOffPrefs {
    const val KEY = "reclaim_on_screen_off"

    /** Default ON, pinned by `ReclaimOnScreenOffPrefsTest` so nobody flips it by accident. */
    const val DEFAULT_ON = true

    /** Pure resolution: the stored value, or the default when nothing was stored. */
    fun resolve(stored: Boolean?): Boolean = stored ?: DEFAULT_ON

    fun enabled(context: Context): Boolean {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val stored: Boolean? = if (prefs.contains(KEY)) prefs.getBoolean(KEY, DEFAULT_ON) else null
        return resolve(stored)
    }

    fun setEnabled(context: Context, on: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit { putBoolean(KEY, on) }
    }
}