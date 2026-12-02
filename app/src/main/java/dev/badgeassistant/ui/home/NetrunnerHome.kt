package dev.badgeassistant.ui.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.badgeassistant.badge.AvatarFrames
import dev.badgeassistant.badge.RealBadge
import dev.badgeassistant.core.AvatarState
import kotlin.math.abs
import kotlin.math.sin

private object Net {
    val base = Color(0xFF050E1A)
    val panel = Color(0xFF0B1C2E)
    val cyan = Color(0xFF3FE0FF)
    val magenta = Color(0xFFFF3D9A)
    val text = Color(0xFFCFE6F5)
    val dim = Color(0xFF5A7A93)
}

@Composable
fun NetrunnerHome(frames: AvatarFrames, model: HomeModel, actions: HomeActions) {
    val t = rememberInfiniteTransition(label = "net")
    val scan by t.animateFloat(0f, 1f, infiniteRepeatable(tween(3200, easing = LinearEasing)), label = "scan")
    val phase by t.animateFloat(0f, 6.283f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "phase")
    val blink by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "blink")
    val accent = if (model.state == AvatarState.TALKING) Net.magenta else Net.cyan
    val small = TextStyle(fontFamily = HomeFonts.chakra, fontWeight = FontWeight.Medium, fontSize = 13.sp, color = Net.dim, letterSpacing = 0.6.sp)

    Box(Modifier.fillMaxSize().background(Net.base)) {
        // faint perspective grid at the bottom of the screen
        Canvas(Modifier.fillMaxSize()) {
            val horizon = size.height * 0.72f
            for (i in 0..10) {
                val y = horizon + (size.height - horizon) * (i / 10f) * (i / 10f)
                drawLine(Net.cyan.copy(alpha = 0.07f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            }
            for (i in -8..8) {
                drawLine(Net.cyan.copy(alpha = 0.06f), Offset(size.width / 2, horizon), Offset(size.width / 2 + i * size.width / 5, size.height), 1.dp.toPx())
            }
        }
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val ready = model.link == RealBadge.Status.READY
                Box(
                    Modifier.border(1.dp, (if (ready) Net.cyan else Net.dim).copy(alpha = .6f), CutCornerShape(topStart = 8.dp, bottomEnd = 8.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) { Text(model.link.word(), style = small.copy(color = if (ready) Net.cyan else Net.dim)) }
                Spacer(Modifier.weight(1f))
                BatteryBadge(model.battery, Net.text, Net.magenta, small.copy(color = Net.text))
            }
            Spacer(Modifier.height(18.dp))

            val frame = CutCornerShape(topStart = 28.dp, bottomEnd = 28.dp)
            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                AvatarOrIntro(frames, model, actions.onTalk, Modifier.fillMaxSize().clip(frame))
                Canvas(Modifier.fillMaxSize()) {
                    // scan line and HUD brackets over the art
                    val y = size.height * scan
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, accent.copy(alpha = .22f), Color.Transparent), y - 40f, y + 40f), Offset(0f, y - 40f), Size(size.width, 80f))
                    val l = 34.dp.toPx(); val w = 2.dp.toPx(); val g = 10.dp.toPx()
                    drawLine(accent, Offset(size.width - l - g, g), Offset(size.width - g, g), w)
                    drawLine(accent, Offset(size.width - g, g), Offset(size.width - g, g + l), w)
                    drawLine(accent, Offset(g, size.height - g), Offset(g + l, size.height - g), w)
                    drawLine(accent, Offset(g, size.height - g - l), Offset(g, size.height - g), w)
                }
                Box(Modifier.fillMaxSize().border(1.5.dp, accent.copy(alpha = .7f), frame))
            }

            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(model.persona.displayName, style = TextStyle(fontFamily = HomeFonts.chakra, fontWeight = FontWeight.SemiBold, fontSize = 42.sp, color = Net.text))
                    Text(model.persona.role(), style = small)
                }
                Column(horizontalAlignment = Alignment.End) {
                    // live signal bars: still when ready, moving when listening or talking
                    Canvas(Modifier.width(92.dp).height(30.dp)) {
                        val n = 9
                        val bw = size.width / (n * 1.6f)
                        for (i in 0 until n) {
                            val live = model.state == AvatarState.TALKING || model.state == AvatarState.LISTENING
                            val h = if (live) 0.25f + 0.75f * abs(sin(phase + i * 0.8f)) else if (model.state == AvatarState.THINKING) 0.2f + 0.6f * ((i + (phase * 2).toInt()) % n == 0).let { if (it) 1f else 0f } else 0.18f
                            drawRect(accent.copy(alpha = if (live || model.state == AvatarState.THINKING) 1f else .4f), Offset(i * bw * 1.6f, size.height * (1 - h)), Size(bw, size.height * h))
                        }
                    }
                    Text(model.state.word(), style = small.copy(color = accent.copy(alpha = if (model.state == AvatarState.IDLE) 1f else blink)))
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(model.hint, style = small.copy(fontSize = 14.sp, color = Net.text.copy(alpha = .75f)))

            if (model.parked) {
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth().clip(CutCornerShape(topStart = 12.dp)).background(Net.panel).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Badge is on its own video", style = small.copy(color = Net.text), modifier = Modifier.weight(1f))
                    OutlinedButton(
                        onClick = actions.onShowAvatar, shape = CutCornerShape(topStart = 8.dp, bottomEnd = 8.dp),
                        border = BorderStroke(1.dp, Net.cyan), colors = ButtonDefaults.outlinedButtonColors(contentColor = Net.cyan),
                    ) { Text("Show avatar", style = small.copy(color = Net.cyan, fontWeight = FontWeight.SemiBold)) }
                }
            }
            Spacer(Modifier.weight(1f))
            val btn = TextStyle(fontFamily = HomeFonts.chakra, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = actions.onScan, modifier = Modifier.weight(1f).height(52.dp),
                    shape = CutCornerShape(topStart = 14.dp, bottomEnd = 14.dp), border = BorderStroke(1.5.dp, Net.magenta),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Net.magenta.copy(alpha = .1f), contentColor = Net.magenta),
                ) { Text(if (model.scan != null) "Scanning..." else "Scan", style = btn) }
                OutlinedButton(
                    onClick = actions.onPeople, modifier = Modifier.weight(1f).height(52.dp),
                    shape = CutCornerShape(topStart = 14.dp, bottomEnd = 14.dp), border = BorderStroke(1.5.dp, Net.magenta),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Net.magenta.copy(alpha = .1f), contentColor = Net.magenta),
                ) { Text("People", style = btn) }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = actions.onTools, modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = CutCornerShape(topStart = 14.dp, bottomEnd = 14.dp), border = BorderStroke(1.5.dp, Net.magenta),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = Net.magenta.copy(alpha = .1f), contentColor = Net.magenta),
            ) { Text("Badge tools", style = btn) }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = actions.onSoundBoard, modifier = Modifier.weight(1f).height(52.dp),
                    shape = CutCornerShape(topStart = 14.dp, bottomEnd = 14.dp), border = BorderStroke(1.5.dp, Net.cyan),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Net.cyan.copy(alpha = .1f), contentColor = Net.cyan),
                ) { Text("Sound board", style = btn) }
                OutlinedButton(
                    onClick = actions.onSettings, modifier = Modifier.weight(1f).height(52.dp),
                    shape = CutCornerShape(topStart = 14.dp, bottomEnd = 14.dp), border = BorderStroke(1.dp, Net.dim),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Net.text),
                ) { Text("Settings", style = btn) }
            }
        }
    }
}
