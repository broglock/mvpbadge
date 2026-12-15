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
    private var showPeople by mutableStateOf(false)
    private var showTools by mutableStateOf(false)
    private var showWifi by mutableStateOf(false)
    private var showTimer by mutableStateOf(false)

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
                    val live by graph.liveController.live.collectAsState()
                    val lightBars = live == null && !showSounds && !showSettings && !showScan && !showPeople && style.light
                    val view = LocalView.current
                    SideEffect {
                        WindowCompat.getInsetsController(window, view).apply {
                            isAppearanceLightStatusBars = lightBars
                            isAppearanceLightNavigationBars = lightBars
                        }
                    }
                    val current = live
                    if (current != null) {
                        // A meeting or recording takes over the screen until it ends, then the previous screen returns.
                        val detail = if (current.kind == dev.badgeassistant.listen.LiveMode.MEETING)
                            graph.memoryStore.memory.value.people.lastOrNull { it.name == current.title }?.detail else null
                        androidx.compose.foundation.layout.Box(Modifier.background(dev.badgeassistant.ui.live.LiveBg).then(inset)) {
                            dev.badgeassistant.ui.live.LiveScreen(current, detail) { graph.liveController.stop() }
                        }
                    } else if (showPeople) {
                        androidx.compose.foundation.layout.Box(Modifier.background(dev.badgeassistant.ui.live.LiveBg).then(inset)) {
                            dev.badgeassistant.ui.people.PeopleScreen(graph.memoryStore, onOpen = { graph.liveController.retryPending() }) { showPeople = false }
                        }
                    } else if (showTimer) {
                        androidx.compose.foundation.layout.Box(Modifier.background(androidx.compose.ui.graphics.Color.Black).then(inset)) {
                            dev.badgeassistant.ui.timer.TimerPhoneScreen(graph.timerController, onStart = { graph.startTimer(it) }) { showTimer = false }
                        }
                    } else if (showWifi) {
                        androidx.compose.foundation.layout.Box(Modifier.background(androidx.compose.ui.graphics.Color(dev.badgeassistant.scan.RadarPainter.BG)).then(inset)) {
                            dev.badgeassistant.ui.scan.WifiScanScreen(graph.wifiScan, onStart = { graph.startWifiScan() }) { showWifi = false }
                        }
                    } else if (showTools) {
                        var toolStatus by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }
                        androidx.compose.foundation.layout.Box(inset) {
                            dev.badgeassistant.ui.tools.ToolsScreen(
                                listOf(
                                    dev.badgeassistant.ui.tools.Tool("Show my card", "A QR code with your details, 60 seconds on the badge.") {
                                        toolStatus = graph.showCard(dev.badgeassistant.card.CardController.Which.CARD)
                                    },
                                    dev.badgeassistant.ui.tools.Tool("Show my LinkedIn", "Your LinkedIn link as a QR code, 60 seconds on the badge.") {
                                        toolStatus = graph.showCard(dev.badgeassistant.card.CardController.Which.LINKEDIN)
                                    },
                                    dev.badgeassistant.ui.tools.Tool("Hide the code", "Back to the avatar.") { graph.cardController.hide(); toolStatus = null },
                                    dev.badgeassistant.ui.tools.Tool("Speaker timer", "A countdown ring on the badge for your talk; the side button pauses it.") {
                                        showTools = false; showTimer = true
                                    },
                                    dev.badgeassistant.ui.tools.Tool("Scan Wi-Fi", "Checks networks around you and the one you're on, about 30 seconds.") {
                                        showTools = false; showWifi = true // its Scan button asks for location permission first
                                    },
                                ),
                                toolStatus,
                            ) { showTools = false }
                        }
                    } else if (showScan) {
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
                                graph.badgeVideos, graph.contentUpdates, graph.parkTimeout, graph.homeStyle, graph.watchStore, graph.conversations, graph.wakeSensitivity, graph.cardStore, graph.starters) { showSettings = false }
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
                                onPeople = { showPeople = true },
                                onTools = { showTools = true },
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
