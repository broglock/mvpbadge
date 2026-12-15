package dev.badgeassistant.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.badgeassistant.badge.AvatarFrames
import dev.badgeassistant.badge.RealBadge
import dev.badgeassistant.core.AvatarState

private object Con {
    val bg = Color(0xFFECEFF3)
    val surface = Color(0xFFFFFFFF)
    val ink = Color(0xFF1B2230)
    val muted = Color(0xFF5E6778)
    val line = Color(0xFFD9DEE5)
    val ok = Color(0xFF1F9D6B)
    val warn = Color(0xFFB7791F)
    val busy = Color(0xFF2F6FEB)
    val bad = Color(0xFFC0392B)
}

private fun stateColor(s: AvatarState) = when (s) {
    AvatarState.IDLE -> Con.muted
    AvatarState.LISTENING -> Con.ok
    AvatarState.THINKING -> Con.warn
    AvatarState.TALKING -> Con.busy
}

@Composable
fun ConsoleHome(frames: AvatarFrames, model: HomeModel, actions: HomeActions) {
    val t = rememberInfiniteTransition(label = "con")
    val live by t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "live")
    val sc by animateColorAsState(stateColor(model.state), label = "sc")
    val body = TextStyle(fontFamily = HomeFonts.franklin, fontWeight = FontWeight(400), fontSize = 15.sp, color = Con.ink)
    val muted = body.copy(color = Con.muted, fontSize = 14.sp)

    Box(Modifier.fillMaxSize().background(Con.bg)) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(model.persona.displayName, style = body.copy(fontSize = 30.sp, fontWeight = FontWeight(700)))
                    Text(model.persona.role(), style = muted)
                }
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(sc.copy(alpha = .12f)).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(8.dp).alpha(if (model.state == AvatarState.IDLE) 1f else live).clip(CircleShape).background(sc))
                    Spacer(Modifier.width(8.dp))
                    Text(model.state.word(), style = body.copy(color = sc, fontWeight = FontWeight(500), fontSize = 14.sp))
                }
            }
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(22.dp))
                    .border(1.dp, Con.line, RoundedCornerShape(22.dp)),
            ) {
                AvatarOrIntro(frames, model, actions.onTalk, Modifier.fillMaxSize())
            }
            Spacer(Modifier.height(16.dp))

            // status table
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Con.surface)) {
                val ready = model.link == RealBadge.Status.READY
                StatusRow("Badge", body, muted) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (ready) Con.ok else Con.warn))
                    Spacer(Modifier.width(8.dp))
                    Text(model.link.word(), style = body)
                }
                HorizontalDivider(color = Con.line, modifier = Modifier.padding(start = 16.dp))
                StatusRow("Battery", body, muted) {
                    BatteryBadge(model.battery, Con.ink, Con.bad, body)
                }
                HorizontalDivider(color = Con.line, modifier = Modifier.padding(start = 16.dp))
                Column(Modifier.padding(16.dp)) {
                    Text("How to talk", style = muted)
                    Spacer(Modifier.height(4.dp))
                    Text(model.hint, style = body)
                }
            }

            if (model.parked) {
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFFFFF4E0)).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Badge is on its own video", style = body, modifier = Modifier.weight(1f))
                    Button(onClick = actions.onShowAvatar, colors = ButtonDefaults.buttonColors(Con.ink, Con.surface), shape = RoundedCornerShape(10.dp)) {
                        Text("Show avatar", style = body.copy(color = Con.surface, fontWeight = FontWeight(500)))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Con.surface)) {
                NavRow("Tracker scan", if (model.scan != null) "Scanning, ${model.scan.size} devices so far" else "Look for Bluetooth trackers around you", body, muted, actions.onScan)
                HorizontalDivider(color = Con.line, modifier = Modifier.padding(start = 16.dp))
                NavRow("People", "People you met and talks you recorded", body, muted, actions.onPeople)
                HorizontalDivider(color = Con.line, modifier = Modifier.padding(start = 16.dp))
                NavRow("Badge tools", "QR card, LinkedIn code and more", body, muted, actions.onTools)
                HorizontalDivider(color = Con.line, modifier = Modifier.padding(start = 16.dp))
                NavRow("Sound board", "Play sounds on the badge speaker", body, muted, actions.onSoundBoard)
                HorizontalDivider(color = Con.line, modifier = Modifier.padding(start = 16.dp))
                NavRow("Settings", "Persona, badge video, volume, API key", body, muted, actions.onSettings)
            }
        }
    }
}

@Composable
private fun StatusRow(label: String, body: TextStyle, muted: TextStyle, value: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = muted, modifier = Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) { value() }
    }
}

@Composable
private fun NavRow(title: String, sub: String, body: TextStyle, muted: TextStyle, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = body.copy(fontWeight = FontWeight(500), fontSize = 16.sp))
            Text(sub, style = muted.copy(fontSize = 13.sp))
        }
        Text("›", style = body.copy(fontSize = 26.sp, color = Con.muted))
    }
}
