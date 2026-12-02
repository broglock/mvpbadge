package dev.badgeassistant.ui.timer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.badgeassistant.timer.Phase
import dev.badgeassistant.timer.TimerColors
import dev.badgeassistant.timer.TimerController
import dev.badgeassistant.timer.clockText
import kotlinx.coroutines.delay

/** Pick a length, then the running timer large (for the lectern) with Pause and Stop. */
@Composable
fun TimerPhoneScreen(controller: TimerController, onStart: (Int) -> Unit, onDone: () -> Unit) {
    BackHandler(onBack = onDone)
    val timer by controller.timer.collectAsState()
    val changes by controller.changes.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(timer) { while (timer != null) { now = System.currentTimeMillis(); delay(250) } }
    val t = timer
    Column(
        Modifier.fillMaxSize().background(Color.Black).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Speaker timer", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
        if (t == null) {
            Text(
                "Shows on the badge with a ring that turns amber, then red. The side button pauses it; " +
                    "while it runs, the wake word is off so nothing in your talk starts a conversation.",
                color = Color.LightGray, fontSize = 14.sp,
            )
            listOf(listOf(5, 10, 15), listOf(20, 30, 45)).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { m -> Button(onClick = { onStart(m) }, Modifier.weight(1f)) { Text("$m min") } }
                }
            }
            var custom by remember { mutableStateOf("") }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    custom, { custom = it.filter(Char::isDigit).take(3) }, Modifier.weight(1f),
                    label = { Text("Minutes (1–120)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Button(onClick = { custom.toIntOrNull()?.let(onStart) }, enabled = custom.toIntOrNull() in 1..120) { Text("Start") }
            }
        } else {
            @Suppress("UNUSED_EXPRESSION") changes // redraw at once on pause/resume
            val v = t.view(now)
            val col = Color(TimerColors.of(v.phase))
            Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val sw = size.minDimension * 0.06f
                    val arc = Size(size.minDimension - sw, size.minDimension - sw)
                    val tl = Offset(sw / 2, sw / 2)
                    drawArc(Color(TimerColors.TRACK), 0f, 360f, false, tl, arc, style = Stroke(sw))
                    if (v.remainingMs > 0) drawArc(col, -90f, 360f * v.fraction, false, tl, arc, style = Stroke(sw, cap = StrokeCap.Round))
                    else drawArc(Color(TimerColors.RED), 0f, 360f, false, tl, arc, style = Stroke(sw))
                }
                val text = when (v.phase) {
                    Phase.TIMES_UP -> "Time's up"
                    Phase.OVERRUN -> "+" + clockText(v.overrunMs)
                    else -> clockText(v.remainingMs)
                }
                Text(
                    text, color = if (v.remainingMs == 0L) Color(TimerColors.RED) else Color.White,
                    fontSize = if (v.phase == Phase.TIMES_UP) 48.sp else 72.sp, fontWeight = FontWeight.Bold,
                )
            }
            if (v.paused) Text("Paused", color = Color.LightGray, fontSize = 18.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = controller::toggle) { Text(if (v.paused) "Resume" else "Pause") }
                OutlinedButton(onClick = controller::stop) { Text("Stop", color = Color.White) }
            }
        }
        OutlinedButton(onClick = onDone) { Text("Back", color = Color.White) }
    }
}
