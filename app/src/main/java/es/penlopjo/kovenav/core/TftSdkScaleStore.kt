package es.penlopjo.kovenav.core

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager

object TftSdkScaleStore {
    private const val REDUCTION = "tft_sdk_reduction"

    fun load(context: Context) {
        val saved = PreferenceManager.getDefaultSharedPreferences(context)
            .getInt(REDUCTION, MirrorFrame.TFT_SDK_REDUCTION_DEFAULT)
        KoveState.tftSdkReduction.value = MirrorFrame.tftSdkReduction(saved)
    }

    fun set(context: Context, reduction: Int) {
        val value = MirrorFrame.tftSdkReduction(reduction)
        if (value == KoveState.tftSdkReduction.value) return
        PreferenceManager.getDefaultSharedPreferences(context).edit { putInt(REDUCTION, value) }
        KoveLog.add("TFT", "reducción del mapa SDK: $value %")
        KoveState.tftSdkReduction.value = value
    }
}
