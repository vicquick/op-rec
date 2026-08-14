package com.oprec.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle

private val OpRecColors = darkColorScheme(
    background = Tok.bg0,
    surface = Tok.bg1,
    primary = Tok.accent,
    onPrimary = Tok.bg0,
    onBackground = Tok.inkHi,
    onSurface = Tok.inkHi,
    outline = Tok.line,
)

private val OpRecTypography = Typography(
    bodyLarge = TextStyle(fontFamily = Grotesk),
    bodyMedium = TextStyle(fontFamily = Grotesk),
    labelLarge = TextStyle(fontFamily = Grotesk),
    titleLarge = TextStyle(fontFamily = Grotesk),
)

@Composable
fun OpRecTheme(content: @Composable () -> Unit) {
    @Suppress("UNUSED_EXPRESSION") isSystemInDarkTheme() // OP-Rec is always dark; force scheme
    MaterialTheme(
        colorScheme = OpRecColors,
        typography = OpRecTypography,
        content = content,
    )
}
