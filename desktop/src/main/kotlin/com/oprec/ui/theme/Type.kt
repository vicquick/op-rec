package com.oprec.ui.theme

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

/**
 * Desktop font loading — same three TTFs as the Android build (bundled under
 * desktop/src/main/resources/font/), loaded straight from the classpath via
 * Compose Desktop's resource-string Font() overload (androidx.compose.ui.text.
 * platform.Font, distinct from the Android-only androidx.compose.ui.text.font.Font
 * resId overload).
 */
private fun hk(weight: Int) = Font(resource = "font/hankengrotesk.ttf", weight = FontWeight(weight))

/** Hanken Grotesk — the UI grotesk. The Android build modulates a variable-font
 *  weight axis; Compose Desktop loads one static instance per requested weight,
 *  visually equivalent for the weights this app actually uses. */
val Grotesk = FontFamily(hk(400), hk(500), hk(600), hk(700))

/** DSEG — instrument LCD readouts ONLY (meter dB, timers, counters). */
val Dseg14 = FontFamily(Font(resource = "font/dseg14_classic.ttf"))
val Dseg7 = FontFamily(Font(resource = "font/dseg7_classic.ttf"))
