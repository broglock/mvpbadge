package dev.badgeassistant.card

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp

/** Settings → My card: the fields, and both codes as they'll look on the badge, to test-scan. */
@Composable
fun MyCardSection(store: CardStore) {
    val card by store.card.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("My card", style = MaterialTheme.typography.titleMedium)
        Text(
            "Say “show my card” or “show my LinkedIn” to put a QR code on the badge. No phone number is included.",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(card.name, { store.set(card.copy(name = it)) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        OutlinedTextField(card.title, { store.set(card.copy(title = it)) }, Modifier.fillMaxWidth(), label = { Text("Title") }, singleLine = true)
        OutlinedTextField(card.company, { store.set(card.copy(company = it)) }, Modifier.fillMaxWidth(), label = { Text("Company") }, singleLine = true)
        OutlinedTextField(card.email, { store.set(card.copy(email = it)) }, Modifier.fillMaxWidth(), label = { Text("Email") }, singleLine = true)
        OutlinedTextField(card.linkedIn, { store.set(card.copy(linkedIn = it)) }, Modifier.fillMaxWidth(), label = { Text("LinkedIn link") }, singleLine = true)
        val linkedIn = CardContent.linkedInUrl(card.linkedIn)
        if (card.linkedIn.isNotBlank() && linkedIn == null) {
            Text("That doesn't look like a LinkedIn profile link (linkedin.com/in/…).", style = MaterialTheme.typography.bodySmall)
        }
        val vcard = CardContent.vcard(card)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            vcard?.let { Preview(it, "Scan to connect") }
            linkedIn?.let { Preview(it, "LinkedIn") }
        }
    }
}

@Composable
private fun Preview(text: String, label: String) {
    val img = remember(text, label) { QrPainter.bitmap(text, label, 368, 368).asImageBitmap() }
    Image(img, contentDescription = "$label code", Modifier.size(150.dp))
}
