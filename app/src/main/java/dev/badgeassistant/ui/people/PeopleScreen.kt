package dev.badgeassistant.ui.people

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dev.badgeassistant.memory.Meeting
import dev.badgeassistant.memory.MemoryRepo
import dev.badgeassistant.memory.Person
import dev.badgeassistant.memory.Recording
import dev.badgeassistant.memory.RelativeTime
import dev.badgeassistant.memory.Segment
import dev.badgeassistant.ui.home.HomeFonts
import dev.badgeassistant.ui.live.LiveAccent
import dev.badgeassistant.ui.live.LiveBg
import dev.badgeassistant.ui.live.LiveDim
import dev.badgeassistant.ui.live.LiveInk
import dev.badgeassistant.ui.live.LiveStop
import dev.badgeassistant.ui.live.clock
import dev.badgeassistant.ui.live.speakerLabel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val body = TextStyle(fontFamily = HomeFonts.barlow, fontSize = 16.sp, color = LiveInk, lineHeight = 22.sp)
private val small = body.copy(fontSize = 13.sp, color = LiveDim, lineHeight = 18.sp)
private val head = TextStyle(fontFamily = HomeFonts.barlowCondensed, fontWeight = FontWeight.SemiBold, color = LiveInk)
private val dateFmt = SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault())

private sealed interface Page {
    data object List : Page
    data class OnePerson(val id: String) : Page
    data class OneRecording(val id: String) : Page
    /** A close contact to edit; null id adds one. */
    data class OneContact(val id: String?) : Page
}

/** People met and talks recorded: lists, details, edit, delete, copy, playback. */
@Composable
fun PeopleScreen(repo: MemoryRepo, onOpen: suspend () -> Unit, onDone: () -> Unit) {
    val memory by repo.memory.collectAsState()
    var page by remember { mutableStateOf<Page>(Page.List) }
    var tab by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { runCatching { onOpen() } }
    BackHandler { if (page == Page.List) onDone() else page = Page.List }
    val now = System.currentTimeMillis()

    Column(Modifier.fillMaxSize().background(LiveBg).padding(horizontal = 20.dp, vertical = 12.dp)) {
        when (val p = page) {
            Page.List -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("People", style = head.copy(fontSize = 32.sp), modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = onDone, shape = RoundedCornerShape(10.dp)) { Text("Done", style = body) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    listOf("People (${memory.people.size})", "Recordings (${memory.recordings.size})", "Close to me (${memory.contacts.size})").forEachIndexed { i, label ->
                        val on = tab == i
                        Text(
                            label, style = body.copy(fontWeight = FontWeight.SemiBold, color = if (on) LiveBg else LiveInk),
                            modifier = Modifier.background(if (on) LiveAccent else Color.Transparent, RoundedCornerShape(50))
                                .clickable(role = Role.Tab) { tab = i }.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
                LazyColumn(Modifier.weight(1f)) {
                    if (tab == 0) {
                        val people = memory.people.sortedByDescending { it.lastMetMs }
                        if (people.isEmpty()) item { Empty("Nobody yet. Say “LiLi, meet my friend John” to start.") }
                        items(people, key = { it.id }) { person -> PersonRow(person, now) { page = Page.OnePerson(person.id) } }
                    } else if (tab == 2) {
                        closeContactItems(memory.contacts, body) { id -> page = Page.OneContact(id) }
                    } else {
                        val recs = memory.recordings.sortedByDescending { it.startMs }
                        if (recs.isEmpty()) item { Empty("No recordings yet. Say “LiLi, start recording” at a talk.") }
                        items(recs, key = { it.id }) { r -> RecordingRow(r) { page = Page.OneRecording(r.id) } }
                    }
                }
            }
            is Page.OnePerson -> memory.people.firstOrNull { it.id == p.id }?.let { PersonDetail(it, repo, now) { page = Page.List } }
                ?: run { page = Page.List }
            is Page.OneRecording -> memory.recordings.firstOrNull { it.id == p.id }?.let { RecordingDetail(it, repo) { page = Page.List } }
                ?: run { page = Page.List }
            is Page.OneContact -> CloseContactEditor(memory.contacts.firstOrNull { it.id == p.id }, repo, body) { page = Page.List }
        }
    }
}

@Composable
private fun Empty(text: String) = Text(text, style = body.copy(color = LiveDim), modifier = Modifier.padding(vertical = 24.dp))

@Composable
private fun PersonRow(p: Person, now: Long, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)) {
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(p.name + (p.detail?.let { " · $it" } ?: ""), style = body.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
            Text(RelativeTime.ago(now, p.lastMetMs), style = small)
        }
        Row(Modifier.padding(bottom = 12.dp)) {
            Text(p.summary.ifBlank { "No notes yet" }, style = small, modifier = Modifier.weight(1f))
            Text("${p.meetings.size} meeting${if (p.meetings.size == 1) "" else "s"}", style = small)
        }
        HorizontalDivider(color = LiveDim.copy(alpha = .25f))
    }
}

@Composable
private fun RecordingRow(r: Recording, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)) {
        Text(r.title, style = body.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(top = 12.dp))
        Text(
            dateFmt.format(Date(r.startMs)) + " · " + clock(r.endMs - r.startMs) + if (r.pendingSummary) " · summary pending" else "",
            style = small, modifier = Modifier.padding(bottom = 12.dp),
        )
        HorizontalDivider(color = LiveDim.copy(alpha = .25f))
    }
}

@Composable
private fun PersonDetail(p: Person, repo: MemoryRepo, now: Long, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var editing by remember(p.id) { mutableStateOf(false) }
    var confirmDelete by remember(p.id) { mutableStateOf(false) }
    var name by remember(p.id) { mutableStateOf(p.name) }
    var detail by remember(p.id) { mutableStateOf(p.detail.orEmpty()) }
    var note by remember(p.id) { mutableStateOf(p.note) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, style = head.copy(fontSize = 30.sp), modifier = Modifier.weight(1f))
                OutlinedButton(onClick = onBack, shape = RoundedCornerShape(10.dp)) { Text("Back", style = body) }
            }
            p.detail?.let { Text(it, style = body.copy(color = LiveDim)) }
            Text("Met ${p.meetings.size} time${if (p.meetings.size == 1) "" else "s"} · last met ${RelativeTime.ago(now, p.lastMetMs)}", style = small)
            Spacer(Modifier.height(12.dp))
            if (editing) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(detail, { detail = it }, label = { Text("Company or topic") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    Button(onClick = {
                        repo.update { m -> m.copy(people = m.people.map { if (it.id == p.id) it.copy(name = name.trim().ifBlank { it.name }, detail = detail.trim().ifBlank { null }, note = note.trim()) else it }) }
                        editing = false
                    }) { Text("Save") }
                    OutlinedButton(onClick = { editing = false }) { Text("Cancel") }
                }
            } else {
                SelectionContainer { Text(p.note.ifBlank { "No notes yet." }, style = body) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    OutlinedButton(onClick = { editing = true }) { Text("Edit") }
                    OutlinedButton(onClick = { copy(ctx, p.name, personText(p)) }) { Text("Copy") }
                    OutlinedButton(onClick = { confirmDelete = true }) { Text("Delete") }
                }
            }
            if (confirmDelete) {
                Column(Modifier.fillMaxWidth().background(LiveStop.copy(alpha = .15f), RoundedCornerShape(12.dp)).padding(12.dp)) {
                    Text("Delete ${p.name} and everything about them?", style = body)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                        Button(onClick = { repo.update { m -> m.copy(people = m.people.filter { it.id != p.id }) }; onBack() },
                            colors = ButtonDefaults.buttonColors(LiveStop, Color.White)) { Text("Delete") }
                        OutlinedButton(onClick = { confirmDelete = false }) { Text("Cancel") }
                    }
                }
            }
            HorizontalDivider(color = LiveDim.copy(alpha = .25f), modifier = Modifier.padding(vertical = 8.dp))
        }
        items(p.meetings.sortedByDescending { it.startMs }, key = { it.id }) { m -> MeetingBlock(m, p.name, ctx) }
    }
}

@Composable
private fun MeetingBlock(m: Meeting, name: String, ctx: Context) {
    val lines = m.cleaned ?: m.raw
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(dateFmt.format(Date(m.startMs)) + " (" + clock(m.endMs - m.startMs) + ")" + if (m.pendingSummary && m.raw.isNotEmpty()) " · summary pending" else "",
            style = body.copy(fontWeight = FontWeight.SemiBold))
        m.summary?.let { Text(it, style = small) }
        SelectionContainer { Column { lines.forEach { TranscriptLine(it, name) } } }
        if (lines.isNotEmpty()) OutlinedButton(onClick = { copy(ctx, "Conversation with $name", transcript(lines, name)) }) { Text("Copy transcript") }
        HorizontalDivider(color = LiveDim.copy(alpha = .25f), modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun TranscriptLine(s: Segment, name: String) {
    val who = speakerLabel(s.speaker, name)
    Text((if (who.isEmpty()) "" else "$who: ") + s.text, style = body, modifier = Modifier.padding(vertical = 3.dp))
}

@Composable
private fun RecordingDetail(r: Recording, repo: MemoryRepo, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var confirmDelete by remember(r.id) { mutableStateOf(false) }
    val file = File(r.audioPath)
    val player = remember(r.id) {
        ExoPlayer.Builder(ctx).build().apply { if (file.exists()) { setMediaItem(MediaItem.fromUri(Uri.fromFile(file))); prepare() } }
    }
    var playing by remember(r.id) { mutableStateOf(false) }
    DisposableEffect(player) {
        val l = object : Player.Listener { override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying } }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.title, style = head.copy(fontSize = 28.sp), modifier = Modifier.weight(1f))
                OutlinedButton(onClick = onBack, shape = RoundedCornerShape(10.dp)) { Text("Back", style = body) }
            }
            Text(dateFmt.format(Date(r.startMs)) + " · " + clock(r.endMs - r.startMs), style = small)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 10.dp)) {
                Button(enabled = file.exists(), onClick = { if (playing) player.pause() else player.play() }) { Text(if (playing) "Pause" else "Play") }
                OutlinedButton(onClick = { copy(ctx, r.title, recordingText(r)) }) { Text("Copy") }
                OutlinedButton(onClick = { confirmDelete = true }) { Text("Delete") }
            }
            if (confirmDelete) {
                Column(Modifier.fillMaxWidth().background(LiveStop.copy(alpha = .15f), RoundedCornerShape(12.dp)).padding(12.dp)) {
                    Text("Delete this recording and its audio?", style = body)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                        Button(onClick = {
                            player.stop()
                            runCatching { file.delete() }
                            repo.update { m -> m.copy(recordings = m.recordings.filter { it.id != r.id }) }
                            onBack()
                        }, colors = ButtonDefaults.buttonColors(LiveStop, Color.White)) { Text("Delete") }
                        OutlinedButton(onClick = { confirmDelete = false }) { Text("Cancel") }
                    }
                }
            }
            if (r.pendingSummary && r.raw.isNotEmpty()) Text("Summary pending", style = small)
            r.summary?.let { Text(it, style = body) }
            if (r.keyPoints.isNotEmpty()) Section("Key points", r.keyPoints)
            if (r.takeaways.isNotEmpty()) Section("Takeaways", r.takeaways)
            HorizontalDivider(color = LiveDim.copy(alpha = .25f), modifier = Modifier.padding(vertical = 8.dp))
            Text("Transcript", style = body.copy(fontWeight = FontWeight.SemiBold))
            SelectionContainer { Column { r.raw.forEach { TranscriptLine(it, "") } } }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Section(title: String, items: List<String>) {
    Text(title, style = body.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(top = 10.dp))
    items.forEach { Row { Text("•", style = body, modifier = Modifier.width(18.dp)); Text(it, style = body) } }
}

private fun transcript(lines: List<Segment>, name: String) =
    lines.joinToString("\n") { s -> speakerLabel(s.speaker, name).let { if (it.isEmpty()) s.text else "$it: ${s.text}" } }

private fun personText(p: Person) = buildString {
    append(p.name); p.detail?.let { append(" (").append(it).append(")") }
    append("\n").append(p.note)
    p.meetings.sortedByDescending { it.startMs }.forEach { m ->
        append("\n\n").append(dateFmt.format(Date(m.startMs))).append("\n").append(transcript(m.cleaned ?: m.raw, p.name))
    }
}

private fun recordingText(r: Recording) = buildString {
    append(r.title).append("\n").append(dateFmt.format(Date(r.startMs)))
    r.summary?.let { append("\n\n").append(it) }
    if (r.keyPoints.isNotEmpty()) append("\n\nKey points:\n").append(r.keyPoints.joinToString("\n") { "- $it" })
    if (r.takeaways.isNotEmpty()) append("\n\nTakeaways:\n").append(r.takeaways.joinToString("\n") { "- $it" })
    append("\n\nTranscript:\n").append(r.raw.joinToString("\n") { it.text })
}

private fun copy(ctx: Context, label: String, text: String) {
    ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text))
}
