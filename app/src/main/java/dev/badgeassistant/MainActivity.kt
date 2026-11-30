package dev.badgeassistant

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import dev.badgeassistant.settings.SettingsScreen
import dev.badgeassistant.ui.FakeBadgeScreen

class MainActivity : ComponentActivity() {
    private var status by mutableStateOf("")
    private var showSettings by mutableStateOf(false)
    private var showSounds by mutableStateOf(false)

    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        startIfAllowed()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = AssistantGraph.get(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface {
                    if (showSounds) {
                        dev.badgeassistant.sounds.SoundBoardScreen(graph.soundBoard) { showSounds = false }
                    } else if (showSettings) {
                        SettingsScreen(graph.keys, graph.badgeMode, graph.conversation.persona, graph.conversation::choosePersona, graph.badgeVideos) { showSettings = false }
                    } else {
                        FakeBadgeScreen(graph.badge, graph.intro.current, status, graph.realBadge.status,
                            graph.realBadge.parked, { graph.realBadge.unpark("app button") }, { showSounds = true }) { showSettings = true }
                    }
                }
            }
        }
        val wanted = arrayOf(
            Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN,
        )
        val missing = wanted.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) startIfAllowed() else askPermissions.launch(missing.toTypedArray())
    }

    private fun micGranted() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun startIfAllowed() {
        if (micGranted()) {
            status = "Say \"LiLi\" or \"Leeroy\", or tap the badge."
            AssistantService.start(this)
        } else {
            status = "Microphone permission is off, so the assistant can't listen. Allow it in Settings > Apps > Badge Assistant > Permissions."
        }
    }
}
