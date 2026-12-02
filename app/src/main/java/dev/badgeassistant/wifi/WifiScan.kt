package dev.badgeassistant.wifi

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import dev.badgeassistant.android.L
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * A ~30 s Wi-Fi sweep: 3 scans (Android allows 4 per 2 minutes in the foreground), the phone's own
 * connection sampled every 2 s, one interception check; then [result].
 */
class WifiScan(private val context: Context, private val scope: CoroutineScope) {
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running
    /** Access points seen so far (for the radar while it runs). */
    private val _nets = MutableStateFlow<List<WifiNet>>(emptyList())
    val nets: StateFlow<List<WifiNet>> = _nets
    private val _result = MutableStateFlow<WifiScanResult?>(null)
    val result: StateFlow<WifiScanResult?> = _result
    private var job: Job? = null

    fun start(onDone: (WifiScanResult) -> Unit = {}) {
        if (_running.value) return
        _running.value = true
        _nets.value = emptyList()
        _result.value = null
        job = scope.launch {
            val r = try { sweep() } finally { _running.value = false }
            L.i("wifi: scan done $r")
            _result.value = r
            onDone(r)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun sweep(): WifiScanResult {
        if (context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return WifiScanResult.Failed(Why.NO_PERMISSION)
        }
        val lm = context.getSystemService(LocationManager::class.java)
        if (!lm.isLocationEnabled) return WifiScanResult.Failed(Why.LOCATION_OFF)
        if (!wifi.isWifiEnabled && !wifi.isScanAlwaysAvailable) return WifiScanResult.Failed(Why.WIFI_OFF)
        val startedAt = SystemClock.elapsedRealtime()
        val seen = LinkedHashMap<String, WifiNet>()
        val samples = mutableListOf<ConnSample>()
        var anyScanStarted = false
        for (i in 0 until SWEEP_MS / SAMPLE_MS) {
            if (i % (SCAN_EVERY_MS / SAMPLE_MS) == 0) {
                @Suppress("DEPRECATION") val ok = runCatching { wifi.startScan() }.getOrDefault(false)
                anyScanStarted = anyScanStarted || ok
                if (!ok) L.i("wifi: scan request refused (throttled), using the latest results")
            }
            // Results Android already had count if they're recent (another app's scan, or ours).
            fresh(startedAt).forEach { seen[WifiRisk.key(it)] = it }
            _nets.value = seen.values.toList()
            sample()?.let { samples += it }
            delay(SAMPLE_MS.toLong())
        }
        if (!anyScanStarted) L.i("wifi: every scan request was refused")
        val nets = seen.values.toList()
        val interception = if (samples.isNotEmpty() && nets.isNotEmpty()) InterceptionCheck.run(context) else null
        return WifiVoice.outcome(nets, samples, interception)
    }

    fun stop() { job?.cancel(); _running.value = false }

    @SuppressLint("MissingPermission")
    private fun fresh(sinceElapsedMs: Long): List<WifiNet> {
        val results: List<ScanResult> = runCatching { wifi.scanResults }.getOrDefault(emptyList())
        val oldest = (sinceElapsedMs - FRESH_MS) * 1000 // ScanResult.timestamp is µs since boot
        return results.filter { it.timestamp >= oldest }.map { r ->
            @Suppress("DEPRECATION")
            val ssid = if (Build.VERSION.SDK_INT >= 33) r.wifiSsid?.toString()?.trim('"') ?: "" else r.SSID ?: ""
            WifiNet(ssid, r.BSSID ?: "", r.capabilities ?: "", r.level, r.frequency)
        }.filter { it.bssid.isNotBlank() }
    }

    /** The phone's current Wi-Fi connection, or null when it isn't on Wi-Fi. */
    @SuppressLint("MissingPermission")
    private fun sample(): ConnSample? {
        @Suppress("DEPRECATION") val info: WifiInfo = wifi.connectionInfo ?: return null
        val bssid = info.bssid ?: return null
        if (info.networkId == -1 || bssid == "02:00:00:00:00:00") return null
        @Suppress("DEPRECATION") val ssid = info.ssid?.trim('"') ?: ""
        val known = _nets.value.firstOrNull { it.bssid.equals(bssid, ignoreCase = true) }
        val security = known?.security ?: securityOf(info)
        return ConnSample(ssid, bssid.uppercase(), security, SystemClock.elapsedRealtime())
    }

    private fun securityOf(info: WifiInfo): Security = if (Build.VERSION.SDK_INT >= 31) when (info.currentSecurityType) {
        WifiInfo.SECURITY_TYPE_OPEN -> Security.OPEN
        WifiInfo.SECURITY_TYPE_WEP -> Security.WEP
        WifiInfo.SECURITY_TYPE_OWE -> Security.OWE
        WifiInfo.SECURITY_TYPE_SAE -> Security.WPA3
        else -> Security.WPA2
    } else Security.WPA2

    private companion object {
        const val SWEEP_MS = 30_000
        const val SAMPLE_MS = 2_000
        const val SCAN_EVERY_MS = 12_000
        const val FRESH_MS = 120_000L
    }
}
