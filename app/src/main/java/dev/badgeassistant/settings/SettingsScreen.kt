package dev.badgeassistant.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import dev.badgeassistant.content.ContentUpdater
import dev.badgeassistant.core.Persona
import dev.badgeassistant.ui.MediaVolumeSlider
import dev.badgeassistant.ui.home.HomeStyle
import dev.badgeassistant.ui.home.HomeStyleStore
import androidx.compose.material3.Switch
import androidx.compose.material3.MaterialTheme
import kotlinx.coroutines.flow.StateFlow

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    store: ApiKeyStore,
    badgeMode: BadgeModeStore,
    persona: StateFlow<Persona>,
    onPersona: (Persona) -> Unit,
    videos: BadgeVideos,
    contentUpdates: ContentUpdater,
    parkTimeout: ParkTimeoutStore,
    homeStyle: HomeStyleStore,
    watch: WatchStore,
    conversations: ConversationsStore,
    wakeSensitivity: WakeSensitivityStore,
    card: dev.badgeassistant.card.CardStore,
    starters: dev.badgeassistant.starter.StarterStore,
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

        val style by homeStyle.style.collectAsState()
        dev.badgeassistant.card.MyCardSection(card)

        dev.badgeassistant.starter.StartersSection(starters)

        val wakeLevel by wakeSensitivity.level.collectAsState()
        Text("Wake word sensitivity")
        dev.badgeassistant.core.WakeSensitivity.entries.forEach { s ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = wakeLevel == s, onClick = { wakeSensitivity.set(s) }),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = wakeLevel == s, onClick = { wakeSensitivity.set(s) })
                Column {
                    Text(s.label)
                    Text(s.hint, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        val conversationsOn by conversations.enabled.collectAsState()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Conversations and recordings")
                Text(
                    "Say “meet my friend John” to remember a conversation, or “start recording” to record a talk. Off: nothing is recorded or remembered.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = conversationsOn, onCheckedChange = { conversations.set(it) })
        }

        val watchOn by watch.enabled.collectAsState()
        val watchMin by watch.minutes.collectAsState()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Watch for trackers in the background")
                Text(
                    "Scans every few minutes and alerts you to a high-risk device, even when the app is closed. Uses more battery.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = watchOn, onCheckedChange = { watch.setEnabled(it) })
        }
        if (watchOn) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Every", Modifier.padding(end = 6.dp))
                WatchStore.CHOICES.forEach { m ->
                    Row(
                        Modifier.selectable(selected = watchMin == m, onClick = { watch.setMinutes(m) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = watchMin == m, onClick = { watch.setMinutes(m) })
                        Text("$m min")
                    }
                }
            }
        }

        Text("App style")
        HomeStyle.entries.forEach { s ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = style == s, onClick = { homeStyle.set(s) }),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = style == s, onClick = { homeStyle.set(s) })
                Column {
                    Text(s.title)
                    Text(s.blurb, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Text("Badge speaker volume")
        MediaVolumeSlider(Modifier.fillMaxWidth())
        Text(
            "The badge speaker only connects while the badge's chat screen is open (in a conversation or on the sound board). " +
                "The phone keeps a separate level for each device, so set the badge's level there.",
            style = MaterialTheme.typography.bodySmall,
        )

        val currentVideo by videos.current.collectAsState()
        val videoStatus by videos.status.collectAsState()
        val clips by videos.clips.collectAsState()
        Text("Badge video (plays when the badge shows nothing else)")
        clips.forEach { clip ->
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

        val updateStatus by contentUpdates.status.collectAsState()
        val busy = updateStatus is ContentUpdater.Status.Checking || updateStatus is ContentUpdater.Status.Downloading
        Button(onClick = { contentUpdates.check { videos.reload() } }, enabled = !busy) {
            Text("Check for new badge videos")
        }
        Text(
            when (val st = updateStatus) {
                ContentUpdater.Status.Checking -> "Looking for new videos\u2026"
                is ContentUpdater.Status.Downloading -> "Downloading ${st.done + 1} of ${st.total}\u2026"
                is ContentUpdater.Status.Updated -> "Added ${st.files} file(s). Pick one above to put it on the badge."
                ContentUpdater.Status.UpToDate -> "Already up to date."
                is ContentUpdater.Status.Failed -> "Couldn't check: ${st.reason}."
                ContentUpdater.Status.Idle -> "New videos are fetched from the project's public repo; the app itself still needs a rebuild."
            },
            style = MaterialTheme.typography.bodySmall,
        )

        val parkMinutes by parkTimeout.minutes.collectAsState()
        Text("After a side press, return to the avatar")
        Text(
            "A second side press blanks the badge and the phone can't see it, so the app brings the avatar back on its own.",
            style = MaterialTheme.typography.bodySmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ParkTimeoutStore.CHOICES.forEach { m ->
                Row(
                    Modifier.selectable(selected = parkMinutes == m, onClick = { parkTimeout.set(m) }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = parkMinutes == m, onClick = { parkTimeout.set(m) })
                    Text(if (m == 0) "Never" else "$m min")
                }
            }
        }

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
