package dev.badgeassistant.ui.people

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.badgeassistant.memory.CloseContact
import dev.badgeassistant.memory.MemoryRepo
import dev.badgeassistant.memory.withContact
import dev.badgeassistant.memory.withoutContact
import dev.badgeassistant.ui.live.LiveAccent
import dev.badgeassistant.ui.live.LiveBg
import dev.badgeassistant.ui.live.LiveDim
import dev.badgeassistant.ui.live.LiveInk
import java.util.UUID

/** The "Close to me" list: people who get a tailored greeting when introduced with their relationship. */
fun LazyListScope.closeContactItems(contacts: List<CloseContact>, body: TextStyle, onOpen: (String?) -> Unit) {
    item {
        Text(
            "Introduce them with the relationship or surname (“LiLi, meet my wife Anna”) and LiLi or Leeroy greets them " +
                "in your style. Nothing is recorded.",
            style = body.copy(color = LiveDim, fontSize = 13.sp), modifier = Modifier.padding(vertical = 8.dp),
        )
        Button(onClick = { onOpen(null) }, colors = ButtonDefaults.buttonColors(LiveAccent, LiveBg)) { Text("Add someone", style = body.copy(color = LiveBg)) }
    }
    items(contacts.sortedBy { it.first.lowercase() }, key = { it.id }) { c ->
        Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(c.id) }) {
            Text("${c.fullName} · ${c.relation}", style = body.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(top = 12.dp))
            Text(c.notes.ifBlank { "No greeting notes yet" }, style = body.copy(color = LiveDim, fontSize = 13.sp), modifier = Modifier.padding(bottom = 12.dp))
            HorizontalDivider(color = LiveDim.copy(alpha = .25f))
        }
    }
}

/** Add or edit one close contact; [existing] null adds. */
@Composable
fun CloseContactEditor(existing: CloseContact?, repo: MemoryRepo, body: TextStyle, onDone: () -> Unit) {
    var first by remember { mutableStateOf(existing?.first ?: "") }
    var surname by remember { mutableStateOf(existing?.surname ?: "") }
    var relation by remember { mutableStateOf(existing?.relation ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var confirmDelete by remember { mutableStateOf(false) }
    val colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiveInk, unfocusedTextColor = LiveInk, focusedLabelColor = LiveAccent, unfocusedLabelColor = LiveDim)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (existing == null) "Add someone close" else existing.fullName, style = body.copy(fontSize = 26.sp, fontWeight = FontWeight.SemiBold))
        OutlinedTextField(first, { first = it }, Modifier.fillMaxWidth(), label = { Text("First name") }, singleLine = true, colors = colors)
        OutlinedTextField(surname, { surname = it }, Modifier.fillMaxWidth(), label = { Text("Surname (optional)") }, singleLine = true, colors = colors)
        OutlinedTextField(relation, { relation = it }, Modifier.fillMaxWidth(), label = { Text("Who they are to you, e.g. my wife") }, singleLine = true, colors = colors)
        val relWord = relation.lowercase().replace("é", "e").split(Regex("[^a-z]+")).lastOrNull { it.isNotBlank() }
        if (relation.isNotBlank() && relWord !in dev.badgeassistant.core.Relations.WORDS) {
            Text(
                "LiLi won't recognise “${relation.trim()}” when you introduce them; use one of: " +
                    dev.badgeassistant.core.Relations.WORDS.sorted().joinToString(", ") + ". Or introduce them by full name.",
                style = body.copy(color = LiveAccent, fontSize = 13.sp),
            )
        }
        OutlinedTextField(
            notes, { notes = it }, Modifier.fillMaxWidth(), minLines = 3, colors = colors,
            label = { Text("How to greet them, e.g. husband jokes, pickleball, her perfect home") },
        )
        Text(
            "Your notes guide the greeting; they're never read out. Introduce them with the relationship (“my neighbour Keith”) " +
                "or the surname, so a stranger with the same first name doesn't get this greeting.",
            style = body.copy(color = LiveDim, fontSize = 13.sp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = {
                    val c = CloseContact(existing?.id ?: UUID.randomUUID().toString(), first.trim(), surname.trim(), relation.trim(), notes.trim())
                    repo.update { it.withContact(c) }
                    onDone()
                },
                enabled = first.isNotBlank() && relation.isNotBlank(),
                colors = ButtonDefaults.buttonColors(LiveAccent, LiveBg),
            ) { Text("Save", style = body.copy(color = LiveBg)) }
            OutlinedButton(onClick = onDone, shape = RoundedCornerShape(10.dp)) { Text("Cancel", style = body) }
            if (existing != null) TextButton(onClick = { confirmDelete = true }) { Text("Delete", style = body.copy(color = LiveDim)) }
        }
    }
    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${existing.fullName}?") },
            text = { Text("They'll be greeted like anyone else from now on.") },
            confirmButton = { TextButton(onClick = { repo.update { it.withoutContact(existing.id) }; confirmDelete = false; onDone() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
