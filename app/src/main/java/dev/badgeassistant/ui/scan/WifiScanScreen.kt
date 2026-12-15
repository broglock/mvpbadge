package dev.badgeassistant.ui.scan

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.badgeassistant.scan.RadarPainter
import dev.badgeassistant.scan.Severity
import dev.badgeassistant.ui.home.HomeFonts
import dev.badgeassistant.wifi.ConnectionReport
import dev.badgeassistant.wifi.WifiFinding
import dev.badgeassistant.wifi.WifiScan
import dev.badgeassistant.wifi.WifiScanResult
import dev.badgeassistant.wifi.WifiVoice

private val Ink = Color(0xFFD6F5EE)
private val Dim = Color(0xFF7FA8A6)
private val Bg = Color(RadarPainter.BG)

/** Wi-Fi radar results: your connection first, then networks by severity, each copyable. */
@Composable
fun WifiScanScreen(scan: WifiScan, onStart: () -> Unit, onDone: () -> Unit) {
    BackHandler(onBack = onDone)
    val running by scan.running.collectAsState()
    val nets by scan.nets.collectAsState()
    val result by scan.result.collectAsState()
    val context = LocalContext.current
    // The Wi-Fi radar needs location permission (Android's rule for Wi-Fi scan results); ask, then start either way.
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions(),
    ) { onStart() }
    val startOrAsk = {
        if (context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED) onStart()
        else ask.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    val body = TextStyle(fontFamily = HomeFonts.barlow, fontSize = 15.sp, color = Ink)
    val head = TextStyle(fontFamily = HomeFonts.barlowCondensed, fontWeight = FontWeight.SemiBold, color = Ink)
    val done = result as? WifiScanResult.Done

    LazyColumn(Modifier.fillMaxSize().background(Bg).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Spacer(Modifier.height(8.dp))
            Text("Wi-Fi radar", style = head.copy(fontSize = 34.sp))
            Text("Checks the networks around you and the one you're on. It doesn't join any network.", style = body.copy(color = Dim))
        }
        item {
            val line = when {
                running -> "Scanning… ${nets.size} networks so far (about 30 seconds)"
                result is WifiScanResult.Failed -> WifiVoice.summary(result!!, dev.badgeassistant.core.Persona.LILI)
                done != null -> "${done.networks} networks checked."
                else -> "Tap Scan to start."
            }
            Text(line, style = body)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = startOrAsk, enabled = !running, colors = ButtonDefaults.buttonColors(Color(RadarPainter.SWEEP), Bg)) {
                    Text(if (running) "Scanning…" else "Scan Wi-Fi", style = body.copy(color = Bg, fontWeight = FontWeight.SemiBold))
                }
                if (done != null) OutlinedButton(onClick = { copy(context, "Wi-Fi scan", allText(done)) }) { Text("Copy all", style = body) }
            }
        }
        done?.connection?.let { c -> item { ConnectionCard(c, body) } }
        if (done != null) {
            val sorted = done.nearby.filter { it.severity != Severity.INFO }.sortedBy { it.severity.ordinal }
            if (sorted.isEmpty()) item { Text("Nothing risky around you.", style = body.copy(color = Dim)) }
            items(sorted, key = { dev.badgeassistant.wifi.WifiRisk.key(it.net) }) { FindingRow(it, body) }
        }
        item {
            OutlinedButton(onClick = onDone, Modifier.padding(vertical = 16.dp)) { Text("Done", style = body) }
        }
    }
}

@Composable
private fun ConnectionCard(c: ConnectionReport, body: TextStyle) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF0B2A33)).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(c.severity)
            Spacer(Modifier.width(10.dp))
            Text("Your connection: ${c.ssid.ifBlank { "Wi-Fi" }}", style = body.copy(fontWeight = FontWeight.SemiBold))
        }
        c.reasons.forEach { Text("• $it", style = body.copy(fontSize = 14.sp)) }
    }
}

@Composable
private fun FindingRow(f: WifiFinding, body: TextStyle) {
    val context = LocalContext.current
    var open by remember(f.net.bssid) { mutableStateOf(false) }
    Column {
        HorizontalDivider(color = Color(RadarPainter.GRID))
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.padding(top = 4.dp)) { Dot(f.severity) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.net.ssid.ifBlank { "(hidden)" }, style = body.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(8.dp))
                    Text(f.severity.label, style = body.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(RadarPainter.color(f.severity))))
                }
                Text(f.reasons.first(), style = body.copy(fontSize = 13.sp))
                if (open) {
                    Spacer(Modifier.height(8.dp))
                    SelectionContainer { Text(details(f), style = body.copy(fontSize = 13.sp, lineHeight = 19.sp)) }
                    OutlinedButton(onClick = { copy(context, f.net.ssid, details(f)) }, shape = RoundedCornerShape(10.dp)) { Text("Copy", style = body.copy(fontSize = 13.sp)) }
                } else {
                    Text("Tap for details", style = body.copy(color = Dim, fontSize = 11.sp))
                }
            }
        }
    }
}

@Composable
private fun Dot(s: Severity) = Box(Modifier.size(12.dp).clip(CircleShape).background(Color(RadarPainter.color(s))))

private fun details(f: WifiFinding): String = buildString {
    val n = f.net
    appendLine("Network: ${n.ssid.ifBlank { "(hidden)" }}")
    appendLine("Address: ${n.bssid.uppercase()}${if (n.randomised) " (made-up address)" else ""}")
    appendLine("Maker prefix: ${n.oui}")
    appendLine("Security: ${n.security.label}${if (n.wps) ", WPS on" else ""}")
    appendLine("Channel: ${n.channel} (${n.freqMhz} MHz)")
    appendLine("Signal: ${n.rssi} dBm")
    appendLine("Severity: ${f.severity.label}")
    f.reasons.forEach { appendLine("- $it") }
    append("Raw: ${n.caps}")
}

private fun allText(d: WifiScanResult.Done): String = buildString {
    d.connection?.let { c -> appendLine("Your connection (${c.ssid}): ${c.severity.label}"); c.reasons.forEach { appendLine("- $it") }; appendLine() }
    d.nearby.sortedBy { it.severity.ordinal }.forEach { appendLine(details(it)); appendLine() }
    append("${d.networks} networks seen.")
}

private fun copy(context: android.content.Context, label: String, text: String) {
    context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
}

