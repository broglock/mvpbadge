package dev.badgeassistant.ui.home

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.badgeassistant.badge.AvatarFrames
import dev.badgeassistant.badge.RealBadge
import dev.badgeassistant.core.AvatarState
import dev.badgeassistant.core.Persona

private object Pk {
    val mint = Color(0xFFC4EEDC)
    val dot = Color(0xFFA9E0C9)
    val lilac = Color(0xFFAE9EF7)
    val lilacDeep = Color(0xFF8E7BEA)
    val butter = Color(0xFFFFE07A)
    val pink = Color(0xFFFF8FB8)
    val ink = Color(0xFF2E2A4F)
    val paper = Color(0xFFFFFDF6)
}

private fun bubbleLine(model: HomeModel): String = when (model.state) {
    AvatarState.IDLE -> if (model.persona == Persona.LILI) "Say \"LiLi\" and I'm all ears!" else "Say \"Leeroy\" when you need me."
    AvatarState.LISTENING -> "I'm listening…"
    AvatarState.THINKING -> "Hmm, let me think…"
    AvatarState.TALKING -> "Here's what I think!"
}

@Composable
fun PocketHome(frames: AvatarFrames, model: HomeModel, actions: HomeActions) {
    val t = rememberInfiniteTransition(label = "pk")
    val bob by t.animateFloat(-4f, 4f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "bob")
    val f = TextStyle(fontFamily = HomeFonts.fredoka, fontWeight = FontWeight(500), fontSize = 16.sp, color = Pk.ink)
    val outline = 3.dp

    Box(Modifier.fillMaxSize().background(Pk.mint)) {
        Canvas(Modifier.fillMaxSize()) {
            val step = 26.dp.toPx()
            var y = 0f; var row = 0
            while (y < size.height) {
                var x = if (row % 2 == 0) 0f else step / 2
                while (x < size.width) { drawCircle(Pk.dot, 2.5.dp.toPx(), Offset(x, y)); x += step }
                y += step; row++
            }
        }
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 22.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val ready = model.link == RealBadge.Status.READY
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(Pk.paper).border(2.dp, Pk.ink, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(if (ready) Color(0xFF34C88A) else Pk.pink))
                    Text(model.link.word(), style = f.copy(fontSize = 13.sp), modifier = Modifier.padding(start = 6.dp))
                }
                Spacer(Modifier.weight(1f))
                Box(Modifier.clip(RoundedCornerShape(50)).background(Pk.paper).border(2.dp, Pk.ink, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 5.dp)) {
                    BatteryBadge(model.battery, Pk.ink, Color(0xFFE5484D), f.copy(fontSize = 13.sp), height = 11.dp)
                }
            }
            Spacer(Modifier.weight(0.5f))

            // speech bubble
            Box(Modifier.offset(y = bob.dp / 2)) {
                Text(
                    bubbleLine(model),
                    style = f.copy(fontSize = 18.sp, fontWeight = FontWeight(600)), textAlign = TextAlign.Center,
                    modifier = Modifier.clip(BubbleShape).background(Pk.paper).border(outline, Pk.ink, BubbleShape)
                        .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 22.dp),
                )
            }
            Spacer(Modifier.height(6.dp))

            // the handheld toy: shell, screen, name plate
            Column(
                Modifier.fillMaxWidth(0.86f).clip(RoundedCornerShape(46.dp)).background(Pk.lilac)
                    .border(outline, Pk.ink, RoundedCornerShape(46.dp)).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(28.dp)).border(outline, Pk.ink, RoundedCornerShape(28.dp))) {
                    AvatarOrIntro(frames, model, actions.onTalk, Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)))
                }
                Spacer(Modifier.height(12.dp))
                Text(model.persona.displayName, style = f.copy(fontSize = 34.sp, fontWeight = FontWeight(600), color = Pk.paper))
                Text("${model.persona.role()}, ${model.state.word().lowercase()}", style = f.copy(fontSize = 14.sp, color = Pk.ink))
            }

            if (model.parked) {
                Spacer(Modifier.height(12.dp))
                ChunkyButton("Show avatar on badge", Pk.butter, f, outline, Modifier.fillMaxWidth(0.86f), actions.onShowAvatar)
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(0.86f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ChunkyButton(if (model.scan != null) "Scanning..." else "Scan", Color(0xFF8FD9FF), f, outline, Modifier.weight(1f), actions.onScan)
                ChunkyButton("People", Color(0xFFB8F0A8), f, outline, Modifier.weight(1f), actions.onPeople)
            }
            Spacer(Modifier.height(12.dp))
            ChunkyButton("Badge tools", Pk.butter, f, outline, Modifier.fillMaxWidth(0.86f), actions.onTools)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(0.86f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ChunkyButton("Sound board", Pk.pink, f, outline, Modifier.weight(1f), actions.onSoundBoard)
                ChunkyButton("Settings", Pk.butter, f, outline, Modifier.weight(1f), actions.onSettings)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Rounded bubble with a little tail at the bottom centre. */
private val BubbleShape = GenericShape { size, _ ->
    val r = 22f * 2.6f
    val tail = 14f * 2.6f
    val bottom = size.height - tail
    addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, bottom, androidx.compose.ui.geometry.CornerRadius(r)))
    moveTo(size.width / 2 - tail, bottom - 1f)
    lineTo(size.width / 2, size.height)
    lineTo(size.width / 2 + tail, bottom - 1f)
    close()
}

@Composable
private fun ChunkyButton(text: String, color: Color, style: TextStyle, outline: androidx.compose.ui.unit.Dp, modifier: Modifier, onClick: () -> Unit) {
    // a raised toy button: dark "shadow" slab under a coloured top
    Box(modifier.height(58.dp)) {
        Box(Modifier.fillMaxSize().padding(top = 5.dp).clip(RoundedCornerShape(20.dp)).background(Pk.ink))
        Box(
            Modifier.fillMaxWidth().height(53.dp).clip(RoundedCornerShape(20.dp)).background(color)
                .border(outline, Pk.ink, RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Text(text, style = style.copy(fontSize = 17.sp, fontWeight = FontWeight(600))) }
    }
}
