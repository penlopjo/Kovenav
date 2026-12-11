package es.penlopjo.kovenav.mirror

import android.content.Context
import android.content.res.Configuration

internal fun tftSdkContext(windowContext: Context, densityDpi: Int): Context =
    windowContext.createConfigurationContext(Configuration().apply { this.densityDpi = densityDpi })
