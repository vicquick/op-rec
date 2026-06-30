package com.oprec.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * TE Industrial palette. Mirrors docs/DESIGN-SYSTEM.md §1 exactly.
 * Warm graphite surfaces, one amber accent, semantic function colours only.
 */
object Tok {
    val bg0 = Color(0xFF121213)
    val bg1 = Color(0xFF1A1A1C)
    val bg2 = Color(0xFF232327)
    val bg3 = Color(0xFF2D2D32)
    val line = Color(0xFF38383F)

    val inkHi = Color(0xFFECEAE4)
    val inkMid = Color(0xFF9C9A91)
    val inkLow = Color(0xFF66645D)

    val accent = Color(0xFFFF7A1A)
    val accentPress = Color(0xFFE06410)
    val accentDim = Color(0xFF5A3216)

    val ok = Color(0xFF43C06B)
    val warn = Color(0xFFF5B73D)
    val clip = Color(0xFFFF3340)

    // bright peak-hold variants (meter)
    val okB = Color(0xFF74E39A)
    val warnB = Color(0xFFFFD473)
    val clipB = Color(0xFFFF6E78)
    val off = bg2
}
