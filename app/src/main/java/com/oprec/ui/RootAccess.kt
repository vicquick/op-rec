package com.oprec.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oprec.capture.Root
import com.oprec.ui.theme.Grotesk
import com.oprec.ui.theme.Tok
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Whether the root app lets OP-Rec work. Without root it can neither record nor see the takes. */
class RootAccess {
    var missing by mutableStateOf(false); private set
    var checking by mutableStateOf(false); private set

    /** Call from the main thread. */
    suspend fun check(): Boolean {
        checking = true
        val ok = withContext(Dispatchers.IO) { Root.check() }
        checking = false
        missing = !ok
        return ok
    }
}

@Composable
fun NoRootNotice(checking: Boolean, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("no root access", color = Tok.inkHi, fontFamily = Grotesk, fontWeight = FontWeight.W600, fontSize = 19.sp)
        Spacer(Modifier.height(10.dp))
        Text(
            "OP-Rec needs root to record and to open your takes. Allow it in your root app, " +
                "for example KernelSU or Magisk, then try again. Your takes are not affected.",
            color = Tok.inkMid, fontFamily = Grotesk, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onRetry, enabled = !checking) {
            Text(if (checking) "checking" else "try again", color = Tok.accent, fontFamily = Grotesk)
        }
    }
}
