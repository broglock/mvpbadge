package dev.badgeassistant.starter

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Settings → Conversation starters: the switch and one line per starter. */
@Composable
fun StartersSection(store: StarterStore) {
    val on by store.enabled.collectAsState()
    val lines by store.lines.collectAsState()
    var text by remember { mutableStateOf(lines.joinToString("\n")) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Conversation starters")
                Text(
                    "Lines that curve around the top of the avatar on the badge, changing every 30 seconds, e.g. “Ask me about Sentinel”. " +
                        "Hidden during conversations, scans and on the badge's own video. Or say “show my starters” / “hide my starters”.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = on, onCheckedChange = store::setEnabled)
        }
        OutlinedTextField(
            text,
            { text = it; store.setLines(it.lines().map(String::trim).filter(String::isNotEmpty)) },
            Modifier.fillMaxWidth(), minLines = 3, label = { Text("One starter per line") },
        )
    }
}
