package dev.badgeassistant.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.badgeassistant.badge.BadgeVideos
import dev.badgeassistant.core.Persona
import kotlinx.coroutines.flow.StateFlow

@Composable
fun SettingsScreen(
    store: ApiKeyStore,
    badgeMode: BadgeModeStore,
    persona: StateFlow<Persona>,
    onPersona: (Persona) -> Unit,
    videos: BadgeVideos,
    onDone: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    var hasKey by remember { mutableStateOf(store.get() != null) }
    val mode by badgeMode.mode.collectAsState()
    val current by persona.collectAsState()

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Persona")
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Persona.entries.forEach { p ->
                Row(
                    Modifier.selectable(selected = current == p, onClick = { onPersona(p) }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = current == p, onClick = { onPersona(p) })
                    Text(p.displayName)
                }
            }
        }

        val currentVideo by videos.current.collectAsState()
        val videoStatus by videos.status.collectAsState()
        Text("Badge video (plays when the badge shows nothing else)")
        videos.clips.forEach { clip ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = currentVideo == clip.id, onClick = { videos.choose(clip.id) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = currentVideo == clip.id, onClick = { videos.choose(clip.id) })
                Text(clip.title)
            }
        }
        Text(
            when (val st = videoStatus) {
                is BadgeVideos.Status.Uploading -> "Putting \"${st.clip.title}\" on the badge…"
                is BadgeVideos.Status.Done -> "\"${st.clip.title}\" is on the badge."
                is BadgeVideos.Status.Failed -> "Couldn't put \"${st.clip.title}\" on the badge: ${st.reason}."
                BadgeVideos.Status.Idle -> ""
            },
        )

        Text("Badge during conversations")
        BadgeMode.entries.forEach { option ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = mode == option, onClick = { badgeMode.set(option) }),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = mode == option, onClick = { badgeMode.set(option) })
                Column {
                    Text(if (option == BadgeMode.AVATAR) "Avatar mode" else "Badge voice mode")
                    Text(
                        if (option == BadgeMode.AVATAR) "Your avatar stays on the badge. The phone listens and speaks (speaker or earbuds)."
                        else "The badge listens and speaks itself, and shows its own chat screen while you talk.",
                    )
                }
            }
        }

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
