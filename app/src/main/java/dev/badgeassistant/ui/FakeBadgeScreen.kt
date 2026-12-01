package dev.badgeassistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import dev.badgeassistant.badge.RealBadge
import dev.badgeassistant.core.FakeBadgeLink
import kotlinx.coroutines.flow.StateFlow

/** The phone's stand-in for the badge: a round 1.7"-style screen. Tap it like the real badge. */
@Composable
fun FakeBadgeScreen(
    badge: FakeBadgeLink,
    introPlaying: StateFlow<ExoPlayer?>,
    status: String,
    realBadge: StateFlow<RealBadge.Status>,
    parked: StateFlow<Boolean>,
    onShowAvatar: () -> Unit,
    onSoundBoard: () -> Unit,
    onSettings: () -> Unit,
) {
    val isParked by parked.collectAsState()
    val real by realBadge.collectAsState()
    val shown by badge.shown.collectAsState()
    val player by introPlaying.collectAsState()
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
    ) {
        val badgeModifier = Modifier.size(260.dp).clip(CircleShape).clickable { badge.simulateTap() }
        val p = player
        if (p != null) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    }
                },
                update = { it.player = p },
                onRelease = { it.player = null },
                modifier = badgeModifier,
            )
        } else {
            AvatarFace(persona = shown.first, state = shown.second, modifier = badgeModifier)
        }
        Text("${shown.first.displayName} · ${shown.second.name.lowercase()}")
        Text(status)
        Text("Badge: ${real.name.lowercase()}")
        if (isParked) {
            // The badge is playing its own video after a side-button press; it does not report
            // presses on that screen, so the avatar comes back from here (or a wake word).
            Button(onClick = onShowAvatar) { Text("Show avatar on badge") }
        }
        OutlinedButton(onClick = onSoundBoard) { Text("Sound board") }
        OutlinedButton(onClick = onSettings) { Text("Settings") }
    }
}
