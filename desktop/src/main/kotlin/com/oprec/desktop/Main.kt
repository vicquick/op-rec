package com.oprec.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import com.oprec.ui.OpRecApp
import com.oprec.ui.theme.OpRecTheme
import com.oprec.ui.theme.Tok

/** OP-Rec desktop entry point — same UI tree as the Android app, in a fixed
 *  phone-proportioned window (the TE-Industrial layout was designed for it). */
fun main() = application {
    val state = initialWindowState()
    Window(
        onCloseRequest = ::exitApplication,
        state = state,
        title = "OP-Rec",
        // same artwork as the APK launcher icon — see desktop/src/main/resources/icon.png
        icon = painterResource("icon.png"),
    ) {
        OpRecTheme {
            Box(Modifier.fillMaxSize().background(Tok.bg0)) {
                OpRecApp()
            }
        }
    }
}

private fun initialWindowState() = WindowState(
    position = WindowPosition(alignment = androidx.compose.ui.Alignment.Center),
    width = 400.dp,
    height = minOf(800, usableHeight() - 48).dp,
)

/** Screen height without panels, so the record button stays visible on small laptops. */
private fun usableHeight(): Int =
    java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds.height
