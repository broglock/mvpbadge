package dev.badgeassistant.ui.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.badgeassistant.badge.AvatarFrames
import dev.badgeassistant.core.AvatarState
import kotlin.math.sin

private object Ink {
    val indigo = Color(0xFF15213B)
    val indigoLift = Color(0xFF22325A)
    val washi = Color(0xFFEDE6D6)
    val washiDim = Color(0xFFA9A496)
    val seal = Color(0xFFC42B2B)
}

@Composable
fun InkHome(frames: AvatarFrames, model: HomeModel, actions: HomeActions) {
    val t = rememberInfiniteTransition(label = "ink")
    val turn by t.animateFloat(0f, 360f, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "turn")
    val body = TextStyle(fontFamily = HomeFonts.nunito, fontWeight = FontWeight(400), fontSize = 15.sp, color = Ink.washiDim, lineHeight = 22.sp)
    // the brush ring turns slowly while she thinks, and holds still otherwise
    val ringTurn = if (model.state == AvatarState.THINKING) turn else -28f

    Box(Modifier.fillMaxSize().background(Ink.indigo)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 28.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(model.link.word(), style = body.copy(fontSize = 13.sp), modifier = Modifier.weight(1f))
                BatteryBadge(model.battery, Ink.washiDim, Ink.seal, body.copy(fontSize = 13.sp))
            }
            Spacer(Modifier.weight(0.6f))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.size(310.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize().rotate(ringTurn)) {
                        // ensō: one brush stroke, thick at the start and dry at the tail, with an open gap
                        val r = size.minDimension / 2 * 0.9f
                        val steps = 64
                        for (i in 0 until steps) {
                            val f = i / steps.toFloat()
                            val w = (20f - 15f * f + 3f * sin(f * 19f)) * density / 2.6f
                            drawArc(
                                Ink.washi.copy(alpha = 0.92f - 0.5f * f * f), startAngle = 300f * f, sweepAngle = 300f / steps + 0.8f,
                                useCenter = false, topLeft = Offset(center.x - r, center.y - r), size = Size(2 * r, 2 * r),
                                style = Stroke(w * 2.2f, cap = StrokeCap.Round),
                            )
                        }
                    }
                    AvatarOrIntro(frames, model, actions.onTalk, Modifier.size(240.dp).clip(CircleShape))
                }
            }
            Spacer(Modifier.height(26.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(model.persona.displayName, style = TextStyle(fontFamily = HomeFonts.gloock, fontSize = 58.sp, color = Ink.washi, lineHeight = 60.sp))
                    Text("${model.persona.role()}, ${model.state.word().lowercase()}", style = body.copy(color = Ink.washi.copy(alpha = .8f), fontSize = 17.sp))
                }
                // name seal (hanko) with the persona's initial
                Box(
                    Modifier.size(58.dp).rotate(-6f).clip(RoundedCornerShape(6.dp)).background(Ink.seal),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(50.dp).clip(RoundedCornerShape(4.dp)).background(Ink.seal), contentAlignment = Alignment.Center) {
                        Text(model.persona.displayName.take(1), style = TextStyle(fontFamily = HomeFonts.gloock, fontSize = 34.sp, color = Ink.washi))
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(model.hint, style = body, modifier = Modifier.widthIn(max = 340.dp))

            if (model.parked) {
                Spacer(Modifier.height(18.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).background(Ink.indigoLift).padding(16.dp)) {
                    Text("The badge is showing its own video.", style = body.copy(color = Ink.washi))
                    Spacer(Modifier.height(6.dp))
                    InkLink("Show avatar on badge", body, actions.onShowAvatar)
                }
            }
            Spacer(Modifier.weight(1f))
            Row {
                InkLink(if (model.scan != null) "Scanning for trackers" else "Scan for trackers", body.copy(fontSize = 18.sp), actions.onScan)
                Spacer(Modifier.width(32.dp))
                InkLink("People", body.copy(fontSize = 18.sp), actions.onPeople)
            }
            Row { InkLink("Badge tools", body.copy(fontSize = 18.sp), actions.onTools) }
            Row {
                InkLink("Sound board", body.copy(fontSize = 18.sp), actions.onSoundBoard)
                Spacer(Modifier.width(32.dp))
                InkLink("Settings", body.copy(fontSize = 18.sp), actions.onSettings)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun InkLink(text: String, style: TextStyle, onClick: () -> Unit) {
    Text(
        text,
        style = style.copy(color = Ink.washi, fontWeight = FontWeight(600), textDecoration = TextDecoration.Underline),
        modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 12.dp, horizontal = 2.dp),
    )
}
