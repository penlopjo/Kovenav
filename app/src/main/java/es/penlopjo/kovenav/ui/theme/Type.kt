package es.penlopjo.kovenav.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * The Material typography, built from [KoveType] so a Material widget (`Button`, `Card`, `TextField`,
 * `Switch`) and a hand-built card of the map screen use **the same scale**. Before this file the
 * Material theme kept its stock scale (a 22 sp title, a 16 sp body) next to hand-written
 * `fontSize = 13.sp` rows, and the menu and the map screen read as two apps.
 */
val Typography = Typography(
    displayLarge = KoveType.title.copy(fontSize = 28.sp, lineHeight = 34.sp),
    displayMedium = KoveType.title.copy(fontSize = 24.sp, lineHeight = 30.sp),
    displaySmall = KoveType.title,
    headlineLarge = KoveType.title,
    headlineMedium = KoveType.section,
    headlineSmall = KoveType.cardTitle,
    titleLarge = KoveType.title,
    titleMedium = KoveType.section,
    titleSmall = KoveType.metaBold,
    bodyLarge = KoveType.body,
    bodyMedium = KoveType.meta,
    bodySmall = KoveType.caption,
    labelLarge = KoveType.label,
    labelMedium = KoveType.meta,
    labelSmall = KoveType.micro.copy(fontWeight = FontWeight.Medium),
)
