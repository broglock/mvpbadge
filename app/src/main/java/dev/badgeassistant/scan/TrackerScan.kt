package dev.badgeassistant.scan

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.bluetooth.BluetoothClass
import android.os.Build
import androidx.core.content.ContextCompat
import dev.badgeassistant.android.L
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Passive Bluetooth LE scan for trackers and other nearby devices. Only listens to advertisements:
 * it never connects to anything. Each scan is saved as JSON in
 * /sdcard/Android/data/dev.badgeassistant/files/scans/ so the results can be reviewed and the
 * severity rules decided from real data.
 */
class TrackerScan(private val context: Context, private val scope: CoroutineScope) {
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running
    private val _sightings = MutableStateFlow<List<Sighting>>(emptyList())
    val sightings: StateFlow<List<Sighting>> = _sightings
    private val _problem = MutableStateFlow<String?>(null)
    /** Why the scan could not run, in words for the owner; null when fine. */
    val problem: StateFlow<String?> = _problem
    private val _logFile = MutableStateFlow<String?>(null)
    val logFile: StateFlow<String?> = _logFile
    private val _startedMs = MutableStateFlow(0L)
    val startedMs: StateFlow<Long> = _startedMs

    private val book = SightingBook()
    private var publisher: Job? = null
    private var file: File? = null

    private val classicReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context, intent: Intent) {
            if (intent.action != BluetoothDevice.ACTION_FOUND) return
            val dev = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
            val rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, (-100).toShort()).toInt()
            val cls = intent.getParcelableExtra<BluetoothClass>(BluetoothDevice.EXTRA_CLASS)
            val name = runCatching { dev.name }.getOrNull()?.trim()?.ifBlank { null }
            // Android's inquiry also surfaces LE-only advertisers; only a Classic/dual radio is really
            // "discoverable" in the pairing-mode sense, so ignore LE-only hits here (the LE scan has them).
            val type = runCatching { dev.type }.getOrDefault(BluetoothDevice.DEVICE_TYPE_UNKNOWN)
            val classic = type == BluetoothDevice.DEVICE_TYPE_CLASSIC || type == BluetoothDevice.DEVICE_TYPE_DUAL
            // Read the real address type; don't assume a discoverable device has a public address.
            val publicAddr = if (Build.VERSION.SDK_INT >= 35) {
                runCatching { dev.addressType == BluetoothDevice.ADDRESS_TYPE_PUBLIC }.getOrNull()
            } else addressLooksPublic(dev.address)
            L.i("scan: classic found ${dev.address} name=$name type=$type public=$publicAddr major=0x%04X rssi=$rssi classic=$classic".format(cls?.majorDeviceClass ?: 0))
            if (!classic) return
            scope.launch {
                book.add(
                    AdvPacket(
                        address = dev.address, rssi = rssi, timeMs = System.currentTimeMillis(), name = name,
                        classicDiscoverable = true, majorClass = cls?.majorDeviceClass, publicAddress = publicAddr, deviceType = type,
                    ),
                )
            }
        }
    }
    private var classicRegistered = false

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val p = result.toPacket()
            scope.launch { book.add(p) }
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            val ps = results.map { it.toPacket() }
            scope.launch { ps.forEach(book::add) }
        }

        override fun onScanFailed(errorCode: Int) {
            L.w("scan: failed $errorCode")
            _problem.value = "The phone refused the Bluetooth scan (error $errorCode). Try again in 30 seconds."
            scope.launch { stop() }
        }
    }

    fun permissionsMissing(): List<String> = listOf(
        Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION,
    ).filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }

    @SuppressLint("MissingPermission")
    fun start() {
        if (_running.value) return
        if (permissionsMissing().isNotEmpty()) {
            _problem.value = "Allow Nearby devices and Location so the scan can see trackers."
            return
        }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        val scanner = adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
        if (scanner == null) {
            _problem.value = "Turn on Bluetooth to scan."
            return
        }
        _problem.value = null
        book.clear()
        _sightings.value = emptyList()
        _startedMs.value = System.currentTimeMillis()
        val dir = context.getExternalFilesDir("scans") ?: File(context.filesDir, "scans")
        dir.mkdirs()
        file = File(dir, "scan-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".json")
        _logFile.value = file?.absolutePath
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setLegacy(false)
            .build()
        runCatching { scanner.startScan(null, settings, callback) }.onFailure {
            L.w("scan: start failed", it)
            _problem.value = "Couldn't start the Bluetooth scan: ${it.message}"
            return
        }
        startClassicInquiry()
        _running.value = true
        L.i("scan: started, log ${file?.name}")
        publisher = scope.launch {
            var n = 0
            while (isActive) {
                _sightings.value = book.all()
                if (++n % 30 == 0) save() // every ~15 s
                if (n % 180 == 0) startClassicInquiry() // re-inquire every ~90 s
                delay(500)
            }
        }
    }

    /** Runs a Classic Bluetooth inquiry (~12 s) to find devices that are discoverable (in pairing mode). */
    @SuppressLint("MissingPermission")
    private fun startClassicInquiry() {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        if (!classicRegistered) {
            context.registerReceiver(classicReceiver, IntentFilter(BluetoothDevice.ACTION_FOUND))
            classicRegistered = true
        }
        runCatching {
            if (adapter.isDiscovering) adapter.cancelDiscovery()
            val ok = adapter.startDiscovery() // ~12 s inquiry; may briefly stutter Bluetooth audio
            L.i("scan: classic inquiry started=$ok")
        }.onFailure { L.w("scan: classic inquiry failed", it) }
    }

    /** Below API 35: a BR/EDR address is public unless the top two bits of the first octet mark it random. */
    private fun addressLooksPublic(address: String): Boolean? =
        address.substringBefore(':').toIntOrNull(16)?.let { (it and 0xC0) != 0xC0 }

    @SuppressLint("MissingPermission")
    private fun stopClassicInquiry() {
        if (classicRegistered) { runCatching { context.unregisterReceiver(classicReceiver) }; classicRegistered = false }
        runCatching { context.getSystemService(BluetoothManager::class.java)?.adapter?.cancelDiscovery() }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        stopClassicInquiry()
        if (!_running.value) return
        runCatching { context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner?.stopScan(callback) }
        publisher?.cancel()
        publisher = null
        _sightings.value = book.all()
        save()
        _running.value = false
        val all = _sightings.value
        L.i("scan: stopped, ${all.size} devices, ${all.count { it.kind.tracker }} trackers, saved ${file?.name}")
    }

    /** Highest severity now, HIGH .. INFO. */
    fun topSeverity(): Severity = book.all().minOfOrNull { Risk.assess(it).severity } ?: Severity.INFO

    /** Devices at the given severity, worst first. */
    fun at(severity: Severity): List<Sighting> = book.all().filter { Risk.assess(it).severity == severity }

    private fun save() {
        val f = file ?: return
        val all = book.all()
        val json = JSONObject()
            .put("started", _startedMs.value)
            .put("saved", System.currentTimeMillis())
            .put("devices", JSONArray(all.map { it.toJson() }))
        runCatching { f.writeText(json.toString(2)) }.onFailure { L.w("scan: save failed", it) }
    }

    private fun Sighting.toJson() = JSONObject()
        .put("address", address)
        .put("kind", kind.name)
        .put("label", kind.label)
        .put("name", name ?: JSONObject.NULL)
        .put("firstSeen", firstSeenMs)
        .put("lastSeen", lastSeenMs)
        .put("seenForSec", seenForMs / 1000)
        .put("packets", packets)
        .put("rssiLast", rssiLast).put("rssiMin", rssiMin).put("rssiMax", rssiMax)
        .put("publicAddress", publicAddress ?: JSONObject.NULL)
        .put("lingeringTracker", lingeringTracker)
        .put("connectable", connectable ?: JSONObject.NULL)
        .put("classicDiscoverable", classicDiscoverable)
        .put("radio", radio)
        .put("deviceType", deviceType ?: JSONObject.NULL)
        .put("majorClass", majorClass?.let { "0x%04X".format(it) } ?: JSONObject.NULL)
        .put("severity", Risk.assess(this).severity.name)
        .put("reasons", JSONArray(Risk.assess(this).reasons))
        .put("manufacturerIds", JSONArray(manufacturerIds.map { "0x%04X".format(it) }))
        .put("serviceUuids", JSONArray(serviceUuids.toList()))
        .put("rawAdv", raw?.joinToString("") { "%02x".format(it) } ?: JSONObject.NULL)

    @SuppressLint("MissingPermission")
    private fun ScanResult.toPacket(): AdvPacket {
        val rec = scanRecord
        val mfr = HashMap<Int, ByteArray>()
        rec?.manufacturerSpecificData?.let { sa -> for (i in 0 until sa.size()) mfr[sa.keyAt(i)] = sa.valueAt(i) }
        val uuids = rec?.serviceUuids.orEmpty().map { short(it.uuid.toString()) }
        val data = rec?.serviceData.orEmpty().mapKeys { short(it.key.uuid.toString()) }
        val publicAddr = if (Build.VERSION.SDK_INT >= 35) {
            runCatching { device.addressType == BluetoothDevice.ADDRESS_TYPE_PUBLIC }.getOrNull()
        } else null
        return AdvPacket(
            address = device.address, rssi = rssi, timeMs = System.currentTimeMillis(),
            name = rec?.deviceName?.trimEnd('\u0000', ' ')?.ifBlank { null }, manufacturer = mfr, serviceUuids = uuids, serviceData = data,
            raw = rec?.bytes?.let { trimRaw(it) }, publicAddress = publicAddr,
            connectable = if (Build.VERSION.SDK_INT >= 26) isConnectable else null,
            deviceType = runCatching { device.type }.getOrNull(),
        )
    }

    /** "0000feed-0000-1000-8000-00805f9b34fb" -> "feed"; other UUIDs unchanged. */
    private fun short(uuid: String): String =
        if (uuid.startsWith("0000") && uuid.endsWith("-0000-1000-8000-00805f9b34fb")) uuid.substring(4, 8) else uuid

    /** Advertisement bytes without the zero padding after the last field. */
    private fun trimRaw(b: ByteArray): ByteArray {
        var i = 0
        while (i < b.size) {
            val len = b[i].toInt() and 0xFF
            if (len == 0) break
            i += len + 1
        }
        return b.copyOf(i.coerceAtMost(b.size))
    }
}
