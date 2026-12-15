package dev.badgeassistant.ui.tools

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** One badge tool: a button with a line saying what it does. */
class Tool(val title: String, val hint: String, val onClick: () -> Unit)

/** "Badge tools" from the home page: QR card, LinkedIn code, Wi-Fi radar, speaker timer. */
@Composable
fun ToolsScreen(tools: List<Tool>, status: String?, onDone: () -> Unit) {
    BackHandler(onBack = onDone)
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Badge tools", style = MaterialTheme.typography.headlineSmall)
        if (!status.isNullOrBlank()) Text(status, style = MaterialTheme.typography.bodyMedium)
        tools.forEach { t ->
            Button(onClick = t.onClick, Modifier.fillMaxWidth()) { Text(t.title) }
            Text(t.hint, style = MaterialTheme.typography.bodySmall)
        }
        OutlinedButton(onClick = onDone) { Text("Done") }
    }
}
