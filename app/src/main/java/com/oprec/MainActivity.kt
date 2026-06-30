package com.oprec

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.ui.Modifier
import com.oprec.ui.OpRecApp
import com.oprec.ui.theme.OpRecTheme
import com.oprec.ui.theme.Tok

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OpRecTheme {
                Box(Modifier.fillMaxSize().background(Tok.bg0).systemBarsPadding()) {
                    OpRecApp()
                }
            }
        }
    }
}
