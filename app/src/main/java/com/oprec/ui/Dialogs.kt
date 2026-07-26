package com.oprec.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oprec.ui.theme.Grotesk
import com.oprec.ui.theme.Tok

/** Text-entry modal (name a take, edit path, etc). */
@Composable
fun NameDialog(
    title: String,
    initial: String,
    confirmLabel: String = "save",
    dismissLabel: String = "cancel",
    allowBlank: Boolean = false,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(TextFieldValue(initial)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontFamily = Grotesk) },
        text = { OutlinedTextField(value = value, onValueChange = { value = it }, singleLine = true) },
        confirmButton = {
            TextButton(onClick = { if (allowBlank || value.text.isNotBlank()) onConfirm(value.text.trim()) }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
        containerColor = Tok.bg1,
    )
}

/**
 * Rename-or-delete modal (long-press a preset or a master version). Name is
 * pre-filled → edit + save to rename. The red delete arms on first tap and
 * needs a second confirming tap before it fires.
 */
@Composable
fun EditDialog(
    title: String,
    initial: String,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(TextFieldValue(initial)) }
    var arming by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontFamily = Grotesk) },
        text = {
            Column {
                OutlinedTextField(value = value, onValueChange = { value = it }, singleLine = true)
                Spacer(Modifier.size(12.dp))
                if (!arming) {
                    TextButton(onClick = { arming = true }) { Text("delete", color = Tok.clip) }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("delete for good?", color = Tok.inkMid, fontFamily = Grotesk, fontSize = 14.sp)
                        Spacer(Modifier.size(8.dp))
                        TextButton(onClick = onDelete) { Text("yes", color = Tok.clip) }
                        TextButton(onClick = { arming = false }) { Text("no") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (value.text.isNotBlank()) onRename(value.text.trim()) }) { Text("save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("cancel") } },
        containerColor = Tok.bg1,
    )
}

/** Single-choice modal — replaces tap-to-cycle. */
@Composable
fun <T> PickDialog(
    title: String,
    options: List<T>,
    label: (T) -> String,
    current: T,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontFamily = Grotesk) },
        text = {
            Column {
                options.forEach { opt ->
                    val selected = opt == current
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                            .clickable { onPick(opt) }.padding(vertical = 12.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            label(opt),
                            color = if (selected) Tok.accent else Tok.inkHi,
                            fontFamily = Grotesk,
                            fontSize = 15.sp,
                        )
                        Spacer(Modifier.weight(1f))
                        if (selected) Box(Modifier.size(8.dp).clip(CircleShape).background(Tok.accent))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("close") } },
        containerColor = Tok.bg1,
    )
}
