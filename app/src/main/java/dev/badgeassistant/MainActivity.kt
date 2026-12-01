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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import dev.badgeassistant.ui.home.HomeActions
import dev.badgeassistant.ui.home.HomeModel
import dev.badgeassistant.ui.home.HomeScreen

class MainActivity : ComponentActivity() {
    companion object { const val ACTION_OPEN_SCAN = "dev.badgeassistant.OPEN_SCAN" }

    private var status by mutableStateOf("")
    private var showSettings by mutableStateOf(false)
    private var showSounds by mutableStateOf(false)
    private var showScan by mutableStateOf(false)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_OPEN_SCAN) showScan = true
    }

    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        startIfAllowed()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = AssistantGraph.get(this)
        if (intent?.action == ACTION_OPEN_SCAN) showScan = true
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface {
                    val inset = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                    val style by graph.homeStyle.style.collectAsState()
                    // dark status-bar icons over the two light styles, light icons everywhere else
                    val lightBars = !showSounds && !showSettings && !showScan && style.light
                    val view = LocalView.current
                    SideEffect {
                        WindowCompat.getInsetsController(window, view).apply {
                            isAppearanceLightStatusBars = lightBars
                            isAppearanceLightNavigationBars = lightBars
                        }
                    }
                    if (showScan) {
                        androidx.compose.runtime.LaunchedEffect(Unit) { graph.proactiveWatch.acknowledge() }
                        androidx.compose.foundation.layout.Box(Modifier.background(androidx.compose.ui.graphics.Color(dev.badgeassistant.scan.RadarPainter.BG)).then(inset)) {
                            dev.badgeassistant.ui.scan.ScanScreen(graph.trackerScan, onStart = { graph.startScan() }, onStop = { graph.stopScan() }) { showScan = false }
                        }
                    } else if (showSounds) {
                        androidx.compose.foundation.layout.Box(inset) {
                            dev.badgeassistant.sounds.SoundBoardScreen(graph.soundBoard) { showSounds = false }
                        }
                    } else if (showSettings) {
                        androidx.compose.foundation.layout.Box(inset) {
                            SettingsScreen(graph.keys, graph.badgeMode, graph.conversation.persona, graph.conversation::choosePersona,
                                graph.badgeVideos, graph.parkTimeout, graph.homeStyle, graph.watchStore, graph.conversations) { showSettings = false }
                        }
                    } else {
                        val shown by graph.badge.shown.collectAsState()
                        val link by graph.realBadge.status.collectAsState()
                        val battery by graph.realBadge.battery.collectAsState()
                        val parked by graph.realBadge.parked.collectAsState()
                        val player by graph.intro.current.collectAsState()
                        val scanning by graph.trackerScan.running.collectAsState()
                        val sightings by graph.trackerScan.sightings.collectAsState()
                        HomeScreen(
                            style, graph.frames,
                            HomeModel(shown.first, shown.second, status, link, battery, parked, player, if (scanning) sightings else null),
                            HomeActions(
                                onTalk = { graph.badge.simulateTap() },
                                onShowAvatar = { graph.realBadge.unpark("app button") },
                                onSoundBoard = { showSounds = true },
                                onSettings = { showSettings = true },
                                onScan = { showScan = true },
                            ),
                        )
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
            status = "Say \"LiLi\" or \"Leeroy\", or tap the avatar to talk."
            AssistantService.start(this)
        } else {
            status = "Microphone permission is off, so the assistant can't listen. Allow it in Settings > Apps > Badge Assistant > Permissions."
        }
    }
}
