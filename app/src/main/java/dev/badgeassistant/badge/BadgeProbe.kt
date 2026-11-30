package dev.badgeassistant.badge

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.ParcelUuid
import com.jieli.jl_audio_decode.callback.OnDecodeStreamCallback
import com.jieli.jl_audio_decode.opus.OpusManager
import com.jieli.jl_audio_decode.opus.model.OpusOption
import com.jieli.jl_rcsp.model.RecordState
import dev.badgeassistant.android.L
import dev.badgeassistant.badge.audio.MicGain
import dev.badgeassistant.badge.audio.Wav
import dev.badgeassistant.badge.jl.JlLink
import dev.badgeassistant.badge.qx.BadgeInfo
import dev.badgeassistant.badge.qx.Qx
import dev.badgeassistant.badge.qx.QxGatt
import dev.badgeassistant.badge.qx.QxParse
import dev.badgeassistant.badge.qx.toHex
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Proof of concept against the real badge (ZRun "E87"/"E01"): connect both links, bind, read
 * badge info, show live frames through camera mode, and record from the badge mic.
 * Driven from the PC with adb broadcasts (debug builds, see DebugHooksReceiver). Everything
 * logs under the BadgeAssistant tag with a "badge:" prefix.
 */
@SuppressLint("MissingPermission")
class BadgeProbe private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val busy = Mutex()
    private val dir = File(context.getExternalFilesDir(null), "badge").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("badge_probe", Context.MODE_PRIVATE)

    private var device: BluetoothDevice? = null
    private var qx: QxGatt? = null
    private val jl by lazy { JlLink(context, scope).also { it.addRecordListener(::onRecordState) } }
    var info: BadgeInfo? = null
        private set

    fun run(name: String, block: suspend () -> Unit) {
        scope.launch {
            if (!busy.tryLock()) { L.i("badge: busy, ignoring $name"); return@launch }
            try {
                L.i("badge: >> $name")
                block()
                L.i("badge: << $name done")
            } catch (t: Throwable) {
                L.w("badge: << $name failed", t)
            } finally {
                busy.unlock()
            }
        }
    }

    // ---------- connect ----------

    suspend fun connect(mac: String?, bind: Boolean) {
        val dev = (mac ?: prefs.getString("mac", null))?.let { adapter().getRemoteDevice(it) } ?: scan()
        if (dev == null) { L.w("badge: no badge found"); return }
        device = dev
        prefs.edit().putString("mac", dev.address).apply()
        L.i("badge: device ${dev.address}")

        val t0 = System.currentTimeMillis()
        val q = QxGatt(context, dev, scope)
        if (!q.connect()) { L.w("badge: QX connect failed"); return }
        qx = q
        L.i("badge: QX connected in ${System.currentTimeMillis() - t0} ms")
        scope.launch { q.frames.collect(::onQxFrame) }

        if (bind) {
            val id = myId()
            val payload = byteArrayOf(0x06) + id + id
            val reply = q.request(Qx.BIND, payload, 5_000) { it.cmd == Qx.BIND_REPLY }
            L.i("badge: bind reply state=${reply?.let { QxParse.bindState(it) }} ${reply?.payload?.toHex()}")
        }
        readInfo()

        val t1 = System.currentTimeMillis()
        val ok = jl.connect(dev)
        L.i("badge: JieLi RCSP ready=$ok in ${System.currentTimeMillis() - t1} ms")
    }

    suspend fun readInfo() {
        val q = qx ?: return
        val r = q.request(Qx.BADGE_INFO_REQ, byteArrayOf(1), 5_000) { it.cmd == Qx.BADGE_INFO && it.payload.firstOrNull()?.toInt() == 1 }
        info = r?.let { QxParse.badgeInfo(it) }
        L.i("badge: info $info")
    }

    fun disconnect() {
        jl.disconnect()
        qx?.close()
        qx = null
        L.i("badge: disconnected")
    }

    private fun myId(): ByteArray {
        val hex = prefs.getString("bind_id", null) ?: (0 until 6).joinToString("") { "%02x".format((0..255).random()) }
            .also { prefs.edit().putString("bind_id", it).apply() }
        return hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    private fun adapter() = (context.getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager).adapter

    /** Scan for the badge: advertises 0xFD00 and manufacturer data starting 0xB3 ("BAJI"). */
    private suspend fun scan(timeoutMs: Long = 15_000): BluetoothDevice? {
        val scanner = adapter().bluetoothLeScanner ?: return null
        val found = CompletableDeferred<BluetoothDevice>()
        val cb = object : ScanCallback() {
            override fun onScanResult(type: Int, r: ScanResult) {
                if (isBadge(r.scanRecord?.bytes)) found.complete(r.device)
            }
        }
        L.i("badge: scanning")
        scanner.startScan(
            listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(Qx.ADVERTISED)).build()),
            ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb,
        )
        val d = withTimeoutOrNull(timeoutMs) { found.await() }
        scanner.stopScan(cb)
        return d
    }

    private fun isBadge(record: ByteArray?): Boolean {
        record ?: return false
        var i = 0
        while (i + 1 < record.size) {
            val len = record[i].toInt() and 0xFF
            if (len == 0) break
            if ((record[i + 1].toInt() and 0xFF) == 0xFF && len >= 2 && (record[i + 2].toInt() and 0xFF) == Qx.ADV_TYPE_BADGE) return true
            i += len + 1
        }
        return false
    }

    // ---------- badge events ----------

    private var previewRequests = 0

    private fun onQxFrame(f: dev.badgeassistant.badge.qx.QxFrame) {
        when (f.cmd) {
            Qx.CAMERA -> if (f.payload.firstOrNull()?.toInt() == Qx.CAMERA_WANTS_PREVIEW) previewRequests++
                else L.i("badge: EVENT camera ${f.payload.toHex()}")
            Qx.CHAT_EVENT -> L.i("badge: EVENT chat ${f.payload.toHex()}")
            Qx.CHAT_VSTREAM -> L.i("badge: EVENT voice stream ${f.payload.toHex()}")
            Qx.AI_RECORD -> L.i("badge: EVENT ai record ${f.payload.toHex()}")
            Qx.BATTERY -> L.i("badge: battery ${QxParse.battery(f)}%")
            Qx.RESPONSE -> {}
            else -> L.i("badge: EVENT other $f")
        }
    }

    // ---------- camera-mode live frames ----------

    suspend fun cameraOpen() {
        val q = qx ?: return L.w("badge: not connected")
        previewRequests = 0
        q.send(Qx.CAMERA, byteArrayOf(Qx.CAMERA_OPEN.toByte()))
        q.send(Qx.FILE_STATE, byteArrayOf(1))
    }

    suspend fun cameraClose() {
        val q = qx ?: return
        q.send(Qx.CAMERA, byteArrayOf(Qx.CAMERA_CLOSE.toByte()))
        q.send(Qx.FILE_STATE, byteArrayOf(0))
        L.i("badge: camera closed; badge asked for $previewRequests previews")
    }

    /** Push one frame as camera preview; returns milliseconds taken, or -1. */
    suspend fun pushFrame(label: String, quality: Int = 60): Long {
        val q = qx ?: return -1L.also { L.w("badge: not connected") }
        if (!jl.ready.value) return -1L.also { L.w("badge: RCSP not ready") }
        val file = renderFrame(label, quality)
        val t0 = System.currentTimeMillis()
        val ack = q.sendAndAck(Qx.FILE_TYPE, byteArrayOf(Qx.FILE_IMAGE_CAPTURE.toByte()))
        val tAck = System.currentTimeMillis() - t0
        val ok = ack == 0 && jl.pushFile(file.absolutePath)
        val ms = System.currentTimeMillis() - t0
        L.i("badge: frame '$label' ${file.length()} B ack=$ack ($tAck ms) transfer ${ms - tAck} ms ok=$ok total $ms ms")
        return if (ok) ms else -1
    }

    /** Cycle the four avatar states [rounds] times and report the frame rate. */
    suspend fun frameLoop(rounds: Int, quality: Int) {
        val labels = listOf("IDLE", "LISTENING", "THINKING", "TALKING")
        val times = mutableListOf<Long>()
        val start = System.currentTimeMillis()
        repeat(rounds) { r -> labels.forEach { l -> pushFrame("$l ${r + 1}", quality).takeIf { it >= 0 }?.let(times::add) } }
        val secs = (System.currentTimeMillis() - start) / 1000.0
        L.i("badge: frame loop ${times.size}/${rounds * 4} ok, %.2f fps, per-frame ms min=%d avg=%d max=%d".format(
            times.size / secs, times.minOrNull() ?: 0, times.average().toLong(), times.maxOrNull() ?: 0))
    }

    private val stateColors = mapOf(
        "IDLE" to Color.rgb(30, 60, 120), "LISTENING" to Color.rgb(20, 130, 70),
        "THINKING" to Color.rgb(150, 100, 20), "TALKING" to Color.rgb(150, 30, 90),
    )

    /** Placeholder avatar frame at the badge's picture size; the file name must stay photopreview.jpeg. */
    private fun renderFrame(label: String, quality: Int): File {
        val w = info?.pictureW ?: 368
        val h = info?.pictureH ?: 368
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (label == "CALIBRATE") {
            drawCalibration(c, w, h)
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
            return File(dir, "photopreview.jpeg").apply { writeBytes(out.toByteArray()) }
        }
        c.drawColor(stateColors[label.substringBefore(' ')] ?: Color.DKGRAY)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER }
        p.textSize = w / 4.5f
        c.drawCircle(w / 2f, h * 0.38f, w * 0.2f, p)
        p.textSize = w / 9f
        c.drawText(label, w / 2f, h * 0.78f, p)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return File(dir, "photopreview.jpeg").apply { writeBytes(out.toByteArray()) }
    }

    /** Ten numbered colour bands top to bottom, plus a yellow circle touching the frame edges. */
    private fun drawCalibration(c: Canvas, w: Int, h: Int) {
        val colors = intArrayOf(
            Color.rgb(200, 30, 30), Color.rgb(230, 120, 20), Color.rgb(200, 200, 20), Color.rgb(40, 170, 40),
            Color.rgb(20, 150, 150), Color.rgb(30, 80, 200), Color.rgb(120, 40, 190), Color.rgb(200, 40, 150),
            Color.rgb(110, 110, 110), Color.rgb(240, 240, 240),
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = h / 13f }
        for (i in 0 until 10) {
            p.color = colors[i]
            c.drawRect(0f, h * i / 10f, w.toFloat(), h * (i + 1) / 10f, p)
            p.color = if (i == 9) Color.BLACK else Color.WHITE
            c.drawText("${i + 1}", w / 2f, h * (i + 0.8f) / 10f, p)
            c.drawText("${i + 1}", w * 0.2f, h * (i + 0.8f) / 10f, p)
            c.drawText("${i + 1}", w * 0.8f, h * (i + 0.8f) / 10f, p)
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = Color.YELLOW
        c.drawCircle(w / 2f, h / 2f, w / 2f - 2f, p)
    }

    // ---------- badge mic ----------

    private var recOpus: ByteArrayOutputStream? = null
    private var recPcm: ByteArrayOutputStream? = null
    private var opus: OpusManager? = null
    private var recEnded: CompletableDeferred<File?>? = null
    private var recStarted: CompletableDeferred<Unit>? = null

    private fun onRecordState(s: RecordState) {
        when (s.state) {
            RecordState.RECORD_STATE_START -> {
                L.i("badge: mic START ${s.recordParam}")
                recOpus = ByteArrayOutputStream()
                recPcm = ByteArrayOutputStream()
                opus = runCatching { OpusManager() }.onFailure { L.w("badge: OpusManager", it) }.getOrNull()?.also { m ->
                    m.startDecodeStream(OpusOption().setHasHead(false).setSampleRate(16000).setChannel(1).setPacketSize(40),
                        object : OnDecodeStreamCallback {
                            override fun onDecodeStream(pcm: ByteArray) { recPcm?.write(pcm) }
                            override fun onStart() {}
                            override fun onComplete(path: String?) {}
                            override fun onError(code: Int, message: String?) { L.w("badge: opus decode error $code $message") }
                        })
                }
                recStarted?.complete(Unit)
            }
            RecordState.RECORD_STATE_WORKING -> s.voiceDataBlock?.let { b ->
                recOpus?.write(b)
                opus?.writeAudioStream(b)
            }
            RecordState.RECORD_STATE_IDLE -> {
                L.i("badge: mic STOP reason=${s.reason} ${s.message}")
                scope.launch {
                    delay(300) // let the decoder drain
                    recEnded?.complete(saveRecording())
                }
            }
        }
    }

    private fun saveRecording(): File? {
        val raw = recOpus?.toByteArray() ?: return null
        opus?.stopDecodeStream(); opus?.release(); opus = null
        val stamp = SimpleDateFormat("HHmmss", Locale.US).format(Date())
        File(dir, "rec_$stamp.opus").writeBytes(raw)
        val pcm = Wav.pcmFromBytes(recPcm?.toByteArray() ?: ByteArray(0))
        recOpus = null; recPcm = null
        L.i("badge: recording ${raw.size} B opus (${raw.size / 40 * 20} ms), ${pcm.size} PCM samples, gain %.1f dB".format(MicGain.gainDb(pcm)))
        if (pcm.isEmpty()) return null
        Wav.write(File(dir, "rec_${stamp}_raw.wav"), pcm)
        val boosted = File(dir, "rec_${stamp}_boosted.wav")
        Wav.write(boosted, MicGain.boost(pcm))
        L.i("badge: saved ${boosted.absolutePath}")
        return boosted
    }

    /** Start the badge mic the way an AI chat screen does, record [seconds], stop. */
    suspend fun mic(seconds: Int, aiType: Int) {
        val q = qx ?: return L.w("badge: not connected")
        if (!jl.ready.value) return L.w("badge: RCSP not ready")
        val t = aiType.toByte()
        recStarted = CompletableDeferred()
        recEnded = CompletableDeferred()
        q.send(Qx.CHAT_OPST, byteArrayOf(Qx.CHAT_SCREEN_OPEN.toByte(), t))
        delay(500)
        val t0 = System.currentTimeMillis()
        q.send(Qx.CHAT_OPST, byteArrayOf(Qx.CHAT_MIC_START.toByte(), t))
        val started = withTimeoutOrNull(3_000) { recStarted?.await() } != null
        L.i("badge: mic started=$started after ${System.currentTimeMillis() - t0} ms")
        if (started) delay(seconds * 1000L)
        q.send(Qx.CHAT_OPST, byteArrayOf(Qx.CHAT_MIC_STOP.toByte(), t))
        val file = withTimeoutOrNull(4_000) { recEnded?.await() }
        q.send(Qx.CHAT_OPST, byteArrayOf(Qx.CHAT_SCREEN_CLOSE.toByte(), t))
        L.i("badge: mic result ${file?.absolutePath}")
    }

    companion object {
        @Volatile private var instance: BadgeProbe? = null
        fun get(context: Context): BadgeProbe =
            instance ?: synchronized(this) { instance ?: BadgeProbe(context.applicationContext).also { instance = it } }
    }
}
