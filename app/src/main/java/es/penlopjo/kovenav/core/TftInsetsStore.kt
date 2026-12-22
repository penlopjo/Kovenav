package es.penlopjo.kovenav.core

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager

object TftInsetsStore {
    private const val TOP = "tft_visible_top"
    private const val BOTTOM = "tft_visible_bottom"

    fun load(context: Context) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        KoveState.tftVisibleInsets.value = TftVisibleArea.Insets(
            prefs.getInt(TOP, TftVisibleArea.TOP_PX),
            prefs.getInt(BOTTOM, TftVisibleArea.BOTTOM_PX),
        ).normalized()
    }

    fun set(context: Context, insets: TftVisibleArea.Insets) {
        val value = insets.normalized()
        if (value == KoveState.tftVisibleInsets.value) return
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            putInt(TOP, value.top)
            putInt(BOTTOM, value.bottom)
        }
        KoveState.tftVisibleInsets.value = value
        KoveLog.add("TFT", "franjas del mapa propio: superior ${value.top} px · inferior ${value.bottom} px")
    }
}
