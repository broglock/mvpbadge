package dev.badgeassistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.badgeassistant.core.FakeBadgeLink

/** The phone's stand-in for the badge: a round 1.7"-style screen. Tap it like the real badge. */
@Composable
fun FakeBadgeScreen(badge: FakeBadgeLink, status: String, onSettings: () -> Unit) {
    val shown by badge.shown.collectAsState()
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
    ) {
        AvatarFace(
            persona = shown.first,
            state = shown.second,
            modifier = Modifier.size(260.dp).clip(CircleShape).clickable { badge.simulateTap() },
        )
        Text("${shown.first.displayName} · ${shown.second.name.lowercase()}")
        Text(status)
        OutlinedButton(onClick = onSettings) { Text("Settings") }
    }
}
