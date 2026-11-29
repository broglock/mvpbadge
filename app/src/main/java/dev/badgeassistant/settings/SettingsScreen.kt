package dev.badgeassistant.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun SettingsScreen(store: ApiKeyStore, onDone: () -> Unit) {
    var input by remember { mutableStateOf("") }
    var hasKey by remember { mutableStateOf(store.get() != null) }

    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Claude API key")
        Text(if (hasKey) "Key saved" else "No key")
        OutlinedTextField(
            value = input,
            onValueChange = { input = it.trim() },
            label = { Text("Paste key") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(enabled = input.isNotBlank(), onClick = {
                store.set(input)
                input = ""
                hasKey = true
            }) { Text("Save") }
            OutlinedButton(onClick = {
                store.clear()
                hasKey = false
            }) { Text("Clear") }
            OutlinedButton(onClick = onDone) { Text("Back") }
        }
    }
}
