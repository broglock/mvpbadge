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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.badgeassistant.badge.AvatarFrames
import dev.badgeassistant.core.AvatarState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private object Cog {
    val navyTop = Color(0xFF1D3866)
    val navyLow = Color(0xFF0A1631)
    val face = Color(0xFF25406A)
    val steel = Color(0xFFB9CBE6)
    val steelDim = Color(0xFF6E84A8)
    val ice = Color(0xFFEEF4FF)
    val sky = Color(0xFF6FC3FF)
    val alert = Color(0xFFFF8A65)
}

/** Flat-topped gear teeth, the same shape as the cog on simple-security.ca and the badge clip. */
fun gearPath(c: Offset, rTooth: Float, rBody: Float, teeth: Int, halfDeg: Float, offsetDeg: Float = 0f, steps: Int = 720): Path {
    val path = Path()
    val half = halfDeg * PI.toFloat() / 180f
    val pitch = 2f * PI.toFloat() / teeth
    val off = offsetDeg * PI.toFloat() / 180f
    for (i in 0 until steps) {
        val a = 2f * PI.toFloat() * i / steps
        val rel = (((a - off) % pitch) + pitch) % pitch
        val r = if (min(rel, pitch - rel) <= half) rTooth else rBody
        val x = c.x + r * sin(a)
        val y = c.y - r * cos(a)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

@Composable
fun CogHome(frames: AvatarFrames, model: HomeModel, actions: HomeActions) {
    val t = rememberInfiniteTransition(label = "cog")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "spin")
    val rock by t.animateFloat(-4f, 4f, infiniteRepeatable(tween(260), RepeatMode.Reverse), label = "rock")
    val pulse by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "pulse")
    val angle = when (model.state) {
        AvatarState.THINKING -> spin
        AvatarState.TALKING -> rock
        else -> 0f
    }
    val label = TextStyle(fontFamily = HomeFonts.barlow, fontSize = 14.sp, color = Cog.steel)

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Cog.navyTop, Cog.navyLow)))) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (model.link == dev.badgeassistant.badge.RealBadge.Status.READY) Cog.sky else Cog.steelDim))
                Text(model.link.word(), style = label, modifier = Modifier.padding(start = 8.dp).weight(1f))
                BatteryBadge(model.battery, Cog.steel, Cog.alert, label)
            }

            Spacer(Modifier.weight(1f))
            Box(Modifier.size(336.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val c = center
                    val r = size.minDimension / 2
                    if (model.state == AvatarState.LISTENING) {
                        drawCircle(Cog.sky.copy(alpha = 0.5f * (1 - pulse)), r * (0.82f + 0.18f * pulse), c, style = Stroke(3.dp.toPx()))
                    }
                    rotate(angle, c) {
                        val gear = gearPath(c, r * 0.98f, r * 0.84f, 8, 11f)
                        drawPath(gear, Brush.radialGradient(listOf(Color(0xFF3A6198), Cog.face, Color(0xFF162746)), c - Offset(r * .3f, r * .4f), r * 1.6f))
                        drawPath(gear, Cog.steel, style = Stroke(2.5.dp.toPx()))
                        for (k in 0 until 24) {
                            val a = k * 15f * PI.toFloat() / 180f
                            drawCircle(Cog.steelDim, 2.dp.toPx(), Offset(c.x + r * .775f * sin(a), c.y - r * .775f * cos(a)))
                        }
                    }
                    drawCircle(Cog.steel, r * 0.72f, c, style = Stroke(4.dp.toPx()))
                }
                AvatarOrIntro(frames, model, actions.onTalk, Modifier.size(234.dp).clip(CircleShape))
            }
            Spacer(Modifier.height(20.dp))
            Text(
                model.persona.displayName,
                style = TextStyle(fontFamily = HomeFonts.barlowCondensed, fontWeight = FontWeight.SemiBold, fontSize = 52.sp, color = Cog.ice, letterSpacing = 1.sp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(model.persona.role(), style = label)
                Spacer(Modifier.size(10.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(if (model.state == AvatarState.IDLE) Cog.face else Cog.sky)
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        model.state.word(),
                        style = label.copy(fontFamily = HomeFonts.barlowCondensed, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                            color = if (model.state == AvatarState.IDLE) Cog.steel else Cog.navyLow),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(model.hint, style = label.copy(fontSize = 15.sp, color = Cog.steel.copy(alpha = .85f)), textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 320.dp))

            if (model.parked) {
                Spacer(Modifier.height(16.dp))
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Cog.face).padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("The badge is showing its own video.", style = label.copy(color = Cog.ice))
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = actions.onShowAvatar, colors = ButtonDefaults.buttonColors(Cog.sky, Cog.navyLow)) {
                        Text("Show avatar on badge", style = label.copy(fontWeight = FontWeight.SemiBold, fontFamily = HomeFonts.barlowCondensed, fontSize = 17.sp, color = Cog.navyLow))
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            val btn = TextStyle(fontFamily = HomeFonts.barlowCondensed, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = actions.onScan, modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(12.dp), border = BorderStroke(1.5.dp, Cog.sky),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Cog.sky),
                ) { Text(if (model.scan != null) "Scanning..." else "Scan for trackers", style = btn) }
                OutlinedButton(
                    onClick = actions.onPeople, modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(12.dp), border = BorderStroke(1.5.dp, Cog.sky),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Cog.sky),
                ) { Text("People", style = btn) }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = actions.onTools, modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(12.dp), border = BorderStroke(1.5.dp, Cog.sky),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Cog.sky),
            ) { Text("Badge tools", style = btn) }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = actions.onSoundBoard, modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(Cog.steel, Cog.navyLow),
                ) { Text("Sound board", style = btn) }
                OutlinedButton(
                    onClick = actions.onSettings, modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(12.dp), border = BorderStroke(1.5.dp, Cog.steel),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Cog.ice),
                ) { Text("Settings", style = btn) }
            }
        }
    }
}
