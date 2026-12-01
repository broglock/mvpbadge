package dev.badgeassistant.sounds

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.badgeassistant.ui.MediaVolumeSlider

private val GROUPS = listOf("cyber" to "Cyber", "ninja" to "Ninja")

@Composable
fun SoundBoardScreen(board: SoundBoard, onDone: () -> Unit) {
    DisposableEffect(board) {
        board.opened()
        onDispose { board.closed() }
    }
    val onBadge by board.onBadge.collectAsState()
    val status by board.status.collectAsState()
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Sound board", style = MaterialTheme.typography.headlineSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Play on badge speaker", Modifier.weight(1f))
            Switch(checked = onBadge, onCheckedChange = board::setOnBadge)
        }
        if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)
        MediaVolumeSlider(Modifier.fillMaxWidth())
        GROUPS.forEach { (group, title) ->
            Text(title, style = MaterialTheme.typography.titleMedium)
            board.sounds.filter { it.group == group }.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { sound ->
                        Button(onClick = { board.play(sound) }, Modifier.weight(1f)) { Text(sound.title) }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        OutlinedButton(onClick = onDone) { Text("Done") }
    }
}
