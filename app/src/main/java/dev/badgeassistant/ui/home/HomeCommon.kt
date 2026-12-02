package dev.badgeassistant.ui.home

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import dev.badgeassistant.badge.AvatarFrames
import dev.badgeassistant.badge.RealBadge
import dev.badgeassistant.core.AvatarState
import dev.badgeassistant.core.Persona
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Everything the main page shows, gathered once so each style only decides how it looks. */
data class HomeModel(
    val persona: Persona,
    val state: AvatarState,
    val hint: String,
    val link: RealBadge.Status,
    val battery: Int?,
    val parked: Boolean,
    val player: ExoPlayer?,
    /** Devices heard so far while a tracker scan runs; null when no scan is running. */
    val scan: List<dev.badgeassistant.scan.Sighting>? = null,
)

class HomeActions(
    val onTalk: () -> Unit,
    val onShowAvatar: () -> Unit,
    val onSoundBoard: () -> Unit,
    val onSettings: () -> Unit,
    val onScan: () -> Unit = {},
    val onPeople: () -> Unit = {},
    /** "Badge tools": QR card, LinkedIn code, Wi-Fi radar, speaker timer. */
    val onTools: () -> Unit = {},
)

/** The five looks of the main page, picked in Settings. */
enum class HomeStyle(val title: String, val blurb: String, val light: Boolean = false) {
    COG("MVP cog", "Navy and steel, the avatar set inside your MVP cog."),
    NETRUNNER("Netrunner", "Cyberpunk heads-up display with scan lines."),
    INK("Ink and seal", "Indigo ink, a brushed ring and a red name seal."),
    CONSOLE("Console", "Light operations console with live status.", light = true),
    POCKET("Pocket pal", "Playful handheld-toy look with chunky buttons.", light = true),
}

class HomeStyleStore(context: Context) {
    private val prefs = context.getSharedPreferences("home_style", Context.MODE_PRIVATE)
    private val _style = MutableStateFlow(
        runCatching { HomeStyle.valueOf(prefs.getString(KEY, null) ?: "") }.getOrDefault(HomeStyle.COG),
    )
    val style: StateFlow<HomeStyle> = _style

    fun set(style: HomeStyle) {
        prefs.edit().putString(KEY, style.name).apply()
        _style.value = style
    }

    private companion object {
        const val KEY = "style"
    }
}

// ---------- words ----------

fun AvatarState.word(): String = when (this) {
    AvatarState.IDLE -> "Ready"
    AvatarState.LISTENING -> "Listening"
    AvatarState.THINKING -> "Thinking"
    AvatarState.TALKING -> "Talking"
}

fun RealBadge.Status.word(): String = when (this) {
    RealBadge.Status.OFF -> "Badge off"
    RealBadge.Status.SEARCHING -> "Looking for badge"
    RealBadge.Status.CONNECTING -> "Connecting"
    RealBadge.Status.READY -> "Badge connected"
}

fun Persona.role(): String = when (this) {
    Persona.LILI -> "Cyber ninja"
    Persona.LEEROY -> "Netrunner"
}

// ---------- avatar ----------

private val FRAME_MS = mapOf(
    AvatarState.IDLE to longArrayOf(2600, 160),  // rest, blink
    AvatarState.LISTENING to longArrayOf(420),
    AvatarState.THINKING to longArrayOf(320),
    AvatarState.TALKING to longArrayOf(140),
)

/** The character art (assets/avatar) for the persona and state, animated like on the badge. */
@Composable
fun AvatarArt(frames: AvatarFrames, persona: Persona, state: AvatarState, modifier: Modifier = Modifier) {
    val bitmaps: List<ImageBitmap> = remember(persona, state) {
        frames.frames(persona, state).mapNotNull { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }
    }
    var i by remember(persona, state) { mutableIntStateOf(0) }
    LaunchedEffect(persona, state, bitmaps.size) {
        if (bitmaps.size < 2) return@LaunchedEffect
        val ms = FRAME_MS.getValue(state)
        while (true) {
            delay(ms[i % ms.size])
            i = (i + 1) % bitmaps.size
        }
    }
    bitmaps.getOrNull(i)?.let {
        Image(
            it, contentDescription = "${persona.displayName}, ${state.word().lowercase()}",
            contentScale = ContentScale.Crop, modifier = modifier,
        )
    }
}

/** The avatar, or the who-are-you intro video while it plays. Tapping starts a conversation. */
@Composable
fun AvatarOrIntro(frames: AvatarFrames, model: HomeModel, onTalk: () -> Unit, modifier: Modifier) {
    val m = modifier.clickable(onClickLabel = "Talk to ${model.persona.displayName}", onClick = onTalk)
    val p = model.player
    val scan = model.scan
    if (scan != null && p == null) {
        // tracker scan running: the radar stands in for the avatar
        Box(m.background(androidx.compose.ui.graphics.Color(dev.badgeassistant.scan.RadarPainter.BG))) {
            dev.badgeassistant.ui.scan.RadarView(scan, Modifier.fillMaxSize())
        }
    } else if (p != null) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                }
            },
            update = { it.player = p },
            onRelease = { it.player = null },
            modifier = m,
        )
    } else {
        Box(m) { AvatarArt(frames, model.persona, model.state, Modifier.fillMaxSize()) }
    }
}

// ---------- battery ----------

/** A small battery drawing with the badge's percentage; "--" until the badge reports. */
@Composable
fun BatteryBadge(percent: Int?, ink: Color, low: Color, text: TextStyle, modifier: Modifier = Modifier, height: Dp = 12.dp) {
    val desc = if (percent == null) "Badge battery unknown" else "Badge battery $percent percent"
    Row(modifier.semantics { contentDescription = desc }, verticalAlignment = Alignment.CenterVertically) {
        BatteryGlyph(percent, ink, low, Modifier.size(width = height * 2.1f, height = height))
        Spacer(Modifier.width(6.dp))
        Text(if (percent == null) "--" else "$percent%", style = text, color = ink)
    }
}

@Composable
fun BatteryGlyph(percent: Int?, ink: Color, low: Color, modifier: Modifier) {
    Canvas(modifier) {
        val stroke = size.height * 0.11f
        val nub = size.width * 0.08f
        val body = Size(size.width - nub - stroke, size.height - stroke)
        val r = CornerRadius(size.height * 0.22f)
        drawRoundRect(ink, Offset(stroke / 2, stroke / 2), body, r, style = Stroke(stroke))
        drawRoundRect(
            ink, Offset(body.width + stroke / 2, size.height * 0.32f),
            Size(nub, size.height * 0.36f), CornerRadius(nub / 2),
        )
        val p = (percent ?: 0).coerceIn(0, 100) / 100f
        if (percent != null) {
            val pad = stroke * 1.6f
            val fillW = (body.width - 2 * pad + stroke) * p
            drawRoundRect(
                if (percent <= 20) low else ink,
                Offset(pad, pad), Size(fillW.coerceAtLeast(stroke), size.height - 2 * pad),
                CornerRadius(size.height * 0.1f),
            )
        }
    }
}
