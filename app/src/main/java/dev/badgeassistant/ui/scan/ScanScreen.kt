package dev.badgeassistant.ui.scan

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.badgeassistant.scan.SightingText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.badgeassistant.scan.DeviceKind
import dev.badgeassistant.scan.RadarPainter
import dev.badgeassistant.scan.Risk
import dev.badgeassistant.scan.Severity
import dev.badgeassistant.scan.Sighting
import dev.badgeassistant.scan.TrackerScan
import dev.badgeassistant.ui.home.HomeFonts

private val Ink = Color(0xFFD6F5EE)
private val Dim = Color(0xFF7FA8A6)
private val Bg = Color(RadarPainter.BG)
private val Sweep = Color(RadarPainter.SWEEP)

/** The animated radar for [sightings]; the sweep turns once every 4 s. */
@Composable
fun RadarView(sightings: List<Sighting>, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "radar")
    val sweep by t.animateFloat(0f, 360f, infiniteRepeatable(tween(4000, easing = LinearEasing)), label = "sweep")
    Canvas(modifier) {
        drawIntoCanvas {
            RadarPainter.draw(it.nativeCanvas, size.width / 2, size.height / 2, size.minDimension / 2, sweep, sightings, System.currentTimeMillis())
        }
    }
}

@Composable
fun ScanScreen(scan: TrackerScan, onStart: () -> Unit, onStop: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val running by scan.running.collectAsState()
    val all by scan.sightings.collectAsState()
    val problem by scan.problem.collectAsState()
    val log by scan.logFile.collectAsState()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onStart() }
    val body = TextStyle(fontFamily = HomeFonts.barlow, fontSize = 15.sp, color = Ink)
    val head = TextStyle(fontFamily = HomeFonts.barlowCondensed, fontWeight = FontWeight.SemiBold, color = Ink)

    val trackers = all.filter { it.kind.tracker && it.kind != DeviceKind.FIND_MY_NEAR_OWNER }
    val lingering = all.count { it.lingeringTracker }

    LazyColumn(
        Modifier.fillMaxSize().background(Bg).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Spacer(Modifier.height(8.dp))
            Text("Tracker scan", style = head.copy(fontSize = 34.sp))
            Text(
                "Listens for Bluetooth trackers and devices around you. It never connects to anything.",
                style = body.copy(color = Dim),
            )
        }
        item {
            RadarView(all, Modifier.fillMaxWidth().aspectRatio(1f).padding(vertical = 8.dp))
        }
        item {
            val high = all.count { Risk.assess(it).severity == Severity.HIGH }
            val medium = all.count { Risk.assess(it).severity == Severity.MEDIUM }
            Text(
                when {
                    !running && all.isEmpty() -> "Start a scan to see what's around you."
                    high > 0 -> "$high high-risk device${if (high > 1) "s" else ""} nearby."
                    medium > 0 -> "$medium device${if (medium > 1) "s" else ""} worth a look, of ${all.size} nearby."
                    else -> "Nothing high-risk. ${all.size} devices nearby."
                },
                style = head.copy(fontSize = 22.sp, color = if (high > 0) Color(RadarPainter.HIGH) else if (medium > 0) Color(RadarPainter.MEDIUM) else Ink),
            )
            problem?.let { Text(it, style = body.copy(color = Color(RadarPainter.TRACKER))) }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (running) {
                    Button(onClick = onStop, colors = ButtonDefaults.buttonColors(Color(RadarPainter.LINGER), Color.White), shape = RoundedCornerShape(12.dp)) {
                        Text("Stop scan", style = head.copy(fontSize = 18.sp, color = Color.White))
                    }
                } else {
                    Button(
                        onClick = {
                            val missing = scan.permissionsMissing()
                            if (missing.isEmpty()) onStart()
                            else ask.launch(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                        },
                        colors = ButtonDefaults.buttonColors(Sweep, Bg), shape = RoundedCornerShape(12.dp),
                    ) { Text("Start scan", style = head.copy(fontSize = 18.sp, color = Bg)) }
                }
                OutlinedButton(onClick = onDone, shape = RoundedCornerShape(12.dp)) { Text("Done", style = head.copy(fontSize = 18.sp)) }
            }
            if (running) Text("The badge shows the radar while the scan runs.", style = body.copy(color = Dim, fontSize = 13.sp), modifier = Modifier.padding(top = 6.dp))
            Legend(body)
            if (all.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { copyToClipboard(context, "Bluetooth scan", SightingText.all(all)) },
                    shape = RoundedCornerShape(10.dp),
                ) { Text("Copy all results", style = body.copy(color = Ink)) }
            }
        }
        items(all, key = { it.address }) { s -> SightingRow(s, body) }
        item {
            log?.let {
                Text("Saved for review: ${it.substringAfter("/Android/")}", style = body.copy(color = Dim, fontSize = 12.sp), modifier = Modifier.padding(vertical = 16.dp))
            }
        }
    }
}

@Composable
private fun Legend(body: TextStyle) {
    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(RadarPainter.HIGH to "High", RadarPainter.MEDIUM to "Medium", RadarPainter.LOW to "Low", RadarPainter.INFO to "Info").forEach { (c, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Color(c)))
                Spacer(Modifier.width(6.dp))
                Text(label, style = body.copy(fontSize = 13.sp, color = Dim))
            }
        }
    }
}

@Composable
private fun SightingRow(s: Sighting, body: TextStyle) {
    val risk = Risk.assess(s)
    val context = LocalContext.current
    var open by remember(s.address) { mutableStateOf(false) }
    Column {
        HorizontalDivider(color = Color(RadarPainter.GRID))
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(Modifier.padding(top = 4.dp).size(12.dp).clip(CircleShape).background(Color(RadarPainter.color(risk.severity))))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(SightingText.title(s), style = body.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f, fill = false))
                    if (risk.severity != Severity.INFO) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            risk.severity.label,
                            style = body.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(RadarPainter.color(risk.severity))),
                        )
                    }
                }
                risk.reasons.firstOrNull()?.let { Text(it, style = body.copy(color = Ink.copy(alpha = .85f), fontSize = 13.sp)) }
                Text(SightingText.summary(s), style = body.copy(color = Dim, fontSize = 12.sp))
                if (open) {
                    Spacer(Modifier.height(8.dp))
                    SelectionContainer {
                        Text(SightingText.details(s), style = body.copy(color = Ink.copy(alpha = .9f), fontSize = 13.sp, lineHeight = 19.sp))
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { copyToClipboard(context, SightingText.title(s), SightingText.details(s)) },
                        shape = RoundedCornerShape(10.dp),
                    ) { Text("Copy", style = body.copy(color = Ink, fontSize = 13.sp)) }
                } else {
                    Text("Tap for details", style = body.copy(color = Dim, fontSize = 11.sp))
                }
            }
        }
    }
}

private fun copyToClipboard(context: android.content.Context, label: String, text: String) {
    val cm = context.getSystemService(android.content.ClipboardManager::class.java)
    cm?.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
}
