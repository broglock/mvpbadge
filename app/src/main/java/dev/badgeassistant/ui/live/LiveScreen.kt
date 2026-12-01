package dev.badgeassistant.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.badgeassistant.listen.LiveMode
import dev.badgeassistant.live.Live
import dev.badgeassistant.memory.Speaker
import dev.badgeassistant.ui.home.HomeFonts
import kotlinx.coroutines.delay

internal val LiveBg = Color(0xFF0A1522)
internal val LiveInk = Color(0xFFE4EEF7)
internal val LiveDim = Color(0xFF8BA1B5)
internal val LiveAccent = Color(0xFF6FC3FF)
internal val LiveStop = Color(0xFFE5484D)

/** Who a transcript line belongs to, as the screens label it. */
internal fun speakerLabel(speaker: Speaker, personName: String): String = when (speaker) {
    Speaker.OWNER -> "You"
    Speaker.OTHER -> personName
    Speaker.UNCLEAR -> "Unclear"
    Speaker.TALK -> ""
}

internal fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** The phone's view of a meeting or recording in progress, with its Stop button. */
@Composable
fun LiveScreen(live: Live, detail: String?, onStop: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(live.startMs) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    val list = rememberLazyListState()
    LaunchedEffect(live.segments.size) { if (live.segments.isNotEmpty()) list.animateScrollToItem(live.segments.size - 1) }

    val body = TextStyle(fontFamily = HomeFonts.barlow, fontSize = 16.sp, color = LiveInk, lineHeight = 22.sp)
    val head = TextStyle(fontFamily = HomeFonts.barlowCondensed, fontWeight = FontWeight.SemiBold, color = LiveInk)
    val meeting = live.kind == LiveMode.MEETING

    Column(Modifier.fillMaxSize().background(LiveBg).padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (meeting) "Meeting with ${live.title}" else "Recording", style = head.copy(fontSize = 28.sp), modifier = Modifier.weight(1f))
            Text(clock(now - live.startMs), style = head.copy(fontSize = 22.sp, color = LiveAccent))
        }
        Text(listOfNotNull(detail, "listening").joinToString(" · "), style = body.copy(color = LiveDim, fontSize = 14.sp))
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = LiveDim.copy(alpha = .3f))
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list) {
            if (live.segments.isEmpty()) {
                item {
                    Text(
                        if (meeting) "The conversation appears here as each person finishes speaking." else "The talk appears here as it's transcribed.",
                        style = body.copy(color = LiveDim), modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
            }
            items(live.segments) { seg ->
                val who = speakerLabel(seg.speaker, live.title)
                Row(Modifier.padding(vertical = 6.dp)) {
                    if (who.isNotEmpty()) {
                        Text("$who:", style = body.copy(fontWeight = FontWeight.SemiBold, color = if (seg.speaker == Speaker.OWNER) LiveAccent else LiveInk),
                            modifier = Modifier.padding(end = 8.dp))
                    }
                    Text(seg.text, style = body)
                }
            }
        }
        Button(
            onClick = onStop, modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(LiveStop, Color.White),
        ) { Text(if (meeting) "Stop conversation" else "Stop recording", style = head.copy(fontSize = 20.sp, color = Color.White)) }
    }
}
