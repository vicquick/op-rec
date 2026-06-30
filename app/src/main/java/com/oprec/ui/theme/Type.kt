@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package com.oprec.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.oprec.R

/** Hanken Grotesk (variable) — the UI grotesk. Weights via FontVariation (API 26+). */
private fun hk(weight: Int) = Font(
    resId = R.font.hankengrotesk,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val Grotesk = FontFamily(hk(400), hk(500), hk(600), hk(700))

/** DSEG — instrument LCD readouts ONLY (meter dB, timers, counters). */
val Dseg14 = FontFamily(Font(R.font.dseg14_classic))
val Dseg7 = FontFamily(Font(R.font.dseg7_classic))
