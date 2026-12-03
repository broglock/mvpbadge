package dev.badgeassistant.badge

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.jieli.jl_audio_decode.callback.OnDecodeStreamCallback
import com.jieli.jl_audio_decode.opus.OpusManager
import com.jieli.jl_audio_decode.opus.model.OpusOption
import com.jieli.jl_rcsp.model.RecordState
import dev.badgeassistant.android.L
import dev.badgeassistant.badge.audio.EndOfSpeech
import dev.badgeassistant.badge.audio.Wav
import dev.badgeassistant.badge.jl.JlLink
import dev.badgeassistant.badge.qx.BadgeInfo
import dev.badgeassistant.badge.qx.Qx
import dev.badgeassistant.badge.qx.QxFrame
import dev.badgeassistant.badge.qx.QxGatt
import dev.badgeassistant.badge.qx.QxParse
import dev.badgeassistant.badge.qx.toHex
import dev.badgeassistant.core.BadgeEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * The real badge (ZRun "E87"/"E01", JieLi chip): keeps both Bluetooth links up, shows JPEG
 * frames through the badge's camera-preview mode, and records from the badge mic.
 * See docs/zrun-protocol.md sections 8-12 for the protocol facts this relies on.
 */
@SuppressLint("MissingPermission")
class RealBadge(private val context: Context, private val scope: CoroutineScope) {
    enum class Status { OFF, SEARCHING, CONNECTING, READY }

    private val _status = MutableStateFlow(Status.OFF)
    val status: StateFlow<Status> = _status
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready

    private val _events = MutableSharedFlow<BadgeEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<BadgeEvent> = _events

    /** Bumped whenever the badge's screen no longer shows our last frame (reconnect, after the mic). */
    private val _redraw = MutableStateFlow(0)
    val redraw: StateFlow<Int> = _redraw
    private val _uploading = MutableStateFlow(false)
    /** True while a wallpaper upload runs: nothing else may be sent to the badge meanwhile. */
    val uploading: StateFlow<Boolean> = _uploading
    private val _parked = MutableStateFlow(false)
    /**
     * True after the owner pressed a side button to leave our avatar: the badge then plays its own
     * video (wallpaper) and we leave its screen alone until the owner presses again.
     */
    val parked: StateFlow<Boolean> = _parked

    private val _battery = MutableStateFlow<Int?>(null)
    /**
     * The badge's battery in percent, or null until it first reports. Kept across the short link
     * drops the badge makes whenever its chat screen closes; asked for on connect and every few minutes.
     */
    val battery: StateFlow<Int?> = _battery

    private val _soundBoard = MutableStateFlow(false)
    /** True while the sound board holds the badge's chat screen open for its speaker. */
    val soundBoard: StateFlow<Boolean> = _soundBoard

    /** Opens the badge's chat screen (its speaker only connects then) and pauses the avatar. */
    suspend fun beginSoundBoard() {
        _soundBoard.value = true
        unpark("sound board")
        chatScreen(true)
    }

    /** Closes the chat screen again; the badge drops the link, reconnects and the avatar returns. */
    suspend fun endSoundBoard() {
        if (!_soundBoard.value) return
        chatScreen(false)
        _soundBoard.value = false
    }

    /** True while a phone-drawn full screen (timer, QR card) owns the side button: a press then doesn't park. */
    @Volatile var holdOnSidePress: () -> Boolean = { false }

    fun unpark(why: String) {
        if (_parked.value) { L.i("badge: unparked ($why)"); _parked.value = false }
    }

    private fun park(why: String) {
        if (!_parked.value) { L.i("badge: parked on the badge video ($why)"); _parked.value = true }
    }

    var info: BadgeInfo? = null
        private set

    private val prefs = context.getSharedPreferences("real_badge", Context.MODE_PRIVATE)
    private val frameFile = File(context.cacheDir, "badge/photopreview.jpeg") // name must stay photopreview.jpeg
    private val ops = Mutex() // one badge-screen operation at a time: frame push or mic session
    private var loop: Job? = null
    private var connectionJobs: Job? = null
    private var batteryJob: Job? = null
    private var qx: QxGatt? = null
    private val jl by lazy { JlLink(context, scope).also { it.addRecordListener(::onRecordState) } }
    @Volatile private var cameraOpen = false
    @Volatile private var cameraOpenedAt = 0L
    @Volatile private var chatOpen = false

    private val _a2dp = MutableStateFlow(false)
    /** True while the badge's A2DP (media audio) link is connected; it only is while its chat screen is open. */
    val a2dp: StateFlow<Boolean> = _a2dp
    private val a2dpReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: android.content.Intent) {
            val d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            if (d?.address != prefs.getString("mac", null)) return
            val st = i.getIntExtra(android.bluetooth.BluetoothProfile.EXTRA_STATE, -1)
            _a2dp.value = st == android.bluetooth.BluetoothProfile.STATE_CONNECTED
            L.i("badge: A2DP state $st")
        }
    }
    private var receiverRegistered = false

    fun start() {
        if (loop?.isActive == true) return
        if (!hasPermissions()) {
            L.w("badge: Bluetooth permissions missing, real badge off")
            return
        }
        if (!receiverRegistered) {
            context.registerReceiver(a2dpReceiver, android.content.IntentFilter(android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED), Context.RECEIVER_EXPORTED)
            receiverRegistered = true
        }
        loop = scope.launch { connectLoop() }
    }

    fun stop() {
        loop?.cancel()
        loop = null
        if (receiverRegistered) { runCatching { context.unregisterReceiver(a2dpReceiver) }; receiverRegistered = false }
        teardown()
        _status.value = Status.OFF
        _battery.value = null
    }

    private fun hasPermissions() = listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        .all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    // ---------- connection ----------

    private suspend fun waitWhileInCall() {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        if (!CallGuard.inCall(audio.mode)) return
        L.i("badge: a call is in progress, connecting after it ends")
        while (CallGuard.inCall(audio.mode)) delay(2_000)
        L.i("badge: call ended, connecting")
    }

    private suspend fun connectLoop() {
        var backoff = 3_000L
        while (true) {
            waitWhileInCall()
            val ok = runCatching { connectOnce() }.onFailure { L.w("badge: connect error", it) }.getOrDefault(false)
            if (ok) {
                backoff = 3_000L
                _ready.value = true
                _status.value = Status.READY
                _redraw.value++
                L.i("badge: READY ${info ?: ""}")
                waitUntilLost()
                L.w("badge: connection lost")
            }
            _ready.value = false
            teardown()
            _status.value = Status.SEARCHING
            if (ok) {
                // A working link just dropped (the badge does this whenever its chat screen
                // closes): it is still in range, and it shows "syncing" until we are back.
                delay(RECONNECT_FAST_MS)
            } else {
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(60_000L)
            }
        }
    }

    /** Debug: sends one raw QX command; replies show in the log as "qx rx". */
    suspend fun sendQx(cmd: Int, payload: ByteArray) {
        qx?.send(cmd, payload) ?: L.w("debug: qx not connected")
    }

    /** Asks for the battery (0x29 {80}, docs/zrun-protocol.md 4.5) now and every few minutes; replies arrive as 0x27. */
    private suspend fun pollBattery(q: QxGatt) {
        while (true) {
            if (!_uploading.value) runCatching { q.send(Qx.REQ_DATA, byteArrayOf(BATTERY_MASK), ackWanted = false) }
                .onFailure { L.w("badge: battery request failed", it) }
            delay(BATTERY_POLL_MS)
        }
    }

    private suspend fun waitUntilLost() {
        val q = qx ?: return
        combine(q.connected, jl.ready) { a, b -> a && b }.first { !it }
    }

    private fun teardown() {
        connectionJobs?.cancel()
        connectionJobs = null
        batteryJob?.cancel()
        batteryJob = null
        runCatching { jl.disconnect() }
        qx?.close()
        qx = null
        cameraOpen = false
        chatOpen = false
        _ready.value = false
    }

    private suspend fun connectOnce(): Boolean {
        _status.value = Status.SEARCHING
        val dev = prefs.getString("mac", null)?.let { adapter().getRemoteDevice(it) } ?: scan() ?: return false
        _status.value = Status.CONNECTING
        L.i("badge: connecting ${dev.address}")
        val q = QxGatt(context, dev, scope)
        if (!q.connect()) return false
        qx = q
        connectionJobs = scope.launch { q.frames.collect(::onQxFrame) }
        prefs.edit().putString("mac", dev.address).apply()

        val id = bindId()
        val bind = q.request(Qx.BIND, byteArrayOf(0x06) + id + id, 5_000) { it.cmd == Qx.BIND_REPLY && it.payload.size > 1 }
        L.i("badge: bind ${bind?.payload?.toHex()}")
        info = q.request(Qx.BADGE_INFO_REQ, byteArrayOf(1), 5_000) { QxParse.badgeInfo(it) != null }?.let(QxParse::badgeInfo)
        batteryJob = scope.launch { pollBattery(q) }
        return jl.connect(dev)
    }

    private fun bindId(): ByteArray {
        val hex = prefs.getString("bind_id", null)
            ?: (0 until 6).joinToString("") { "%02x".format((0..255).random()) }.also { prefs.edit().putString("bind_id", it).apply() }
        return hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    private fun adapter() = (context.getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager).adapter

    /** The badge advertises 0xFD00 with manufacturer data starting 0xB3 ("BAJI", badge). */
    private suspend fun scan(timeoutMs: Long = 15_000): BluetoothDevice? {
        val scanner = adapter().bluetoothLeScanner ?: return null
        val found = CompletableDeferred<BluetoothDevice>()
        val cb = object : ScanCallback() {
            override fun onScanResult(type: Int, r: ScanResult) {
                if (isBadge(r.scanRecord?.bytes)) found.complete(r.device)
            }
        }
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
        while (i + 2 < record.size) {
            val len = record[i].toInt() and 0xFF
            if (len == 0) break
            if ((record[i + 1].toInt() and 0xFF) == 0xFF && (record[i + 2].toInt() and 0xFF) == Qx.ADV_TYPE_BADGE) return true
            i += len + 1
        }
        return false
    }

    private fun onQxFrame(f: QxFrame) {
        val first = f.payload.firstOrNull()?.toInt()?.and(0xFF)
        // While parked we send nothing, so anything the badge starts itself is the owner's press.
        if (QxParse.isMenuChat(f.cmd, first, chatOpen)) {
            // Apps -> ChatGPT in the badge's own menu: start a conversation instead of a dead end.
            L.i("badge: chat picked in the badge menu, starting a conversation")
            if (_parked.value) unpark("badge menu chat")
            scope.launch {
                delay(MENU_CHAT_SETTLE_MS) // let the badge's own close (0xE0 {06}) land before we open ours
                _events.tryEmit(BadgeEvent.Talk)
            }
            return
        }
        if (_parked.value && !QxParse.isReplyToUs(f.cmd)) {
            L.i("badge: event while parked: $f")
            unpark("badge event ${"%02X".format(f.cmd)}")
            return
        }
        when (f.cmd) {
            Qx.CAMERA -> when (first) {
                1, 3 -> { L.i("badge: shutter (tap)"); _events.tryEmit(BadgeEvent.Tap) }
                Qx.CAMERA_CLOSE -> {
                    // The badge echoes this right after we open camera mode, and when our chat
                    // screen replaces it; later, with the avatar up, it means a side-button press.
                    val pressed = cameraOpen && !chatOpen && !_uploading.value &&
                        System.currentTimeMillis() - cameraOpenedAt > CAMERA_ECHO_MS
                    cameraOpen = false
                    L.i("badge: left camera mode${if (pressed) " (side button)" else ""}")
                    if (pressed && holdOnSidePress()) {
                        // A full-screen picture (timer, QR card) handles the press itself; don't park on the video.
                        L.i("badge: side press on a phone screen, not parking")
                        _redraw.value++ // the press left camera mode: draw the screen again
                        _events.tryEmit(BadgeEvent.SidePress)
                    } else if (pressed) {
                        park("side button on the avatar")
                        _events.tryEmit(BadgeEvent.SidePress) // e.g. ends a talk recording, which keeps the avatar up
                    }
                }
                Qx.CAMERA_WANTS_PREVIEW -> {}
                else -> L.i("badge: camera event ${f.payload.toHex()}")
            }
            Qx.CHAT_EVENT -> {
                when (first) {
                    6 -> {
                        // A side-button press on the chat screen sends this (the badge treats the
                        // buttons as "back"); so does the badge echoing our own close. Only a close
                        // we did not ask for means the owner wants out: end the conversation.
                        val wasOpen = chatOpen
                        chatOpen = false
                        if (wasOpen && _soundBoard.value) {
                            // Side button on the sound board's chat screen: not a conversation to end.
                            L.i("badge: owner left the chat screen during the sound board")
                        } else if (wasOpen) {
                            L.i("badge: owner left the chat screen (side button), ending the conversation")
                            park("side button ended the conversation")
                            _events.tryEmit(BadgeEvent.LeftChat)
                        } else {
                            L.i("badge: closed its chat screen")
                        }
                    }
                    // 0xE0 {04} arrives by itself ~0.7 s after the badge's mic starts: not a press (2026-11-30).
                    else -> L.i("badge: chat event ${f.payload.toHex()}")
                }
            }
            Qx.BATTERY -> QxParse.battery(f)?.let { pct ->
                if (pct != _battery.value) L.i("badge: battery $pct%")
                _battery.value = pct
            }
            Qx.RESPONSE, Qx.BADGE_INFO, Qx.BIND_REPLY -> {}
            else -> L.i("badge: event $f")
        }
    }

    /**
     * Pairs (bonds) the badge for classic Bluetooth audio, so Android connects its speaker (A2DP)
     * and headset (HFP) profiles. The badge is not discoverable for classic Bluetooth, but pairing
     * by its known address works; ZRun does the same. Returns the bond state after trying.
     */
    suspend fun pairAudio(timeoutMs: Long = 30_000): Int {
        val mac = prefs.getString("mac", null) ?: return BluetoothDevice.BOND_NONE.also { L.w("badge: pair: address unknown, connect first") }
        val dev = adapter().getRemoteDevice(mac)
        L.i("badge: pair: bond state before ${dev.bondState}")
        if (dev.bondState == BluetoothDevice.BOND_BONDED) return dev.bondState.also { discoverAudioServices(dev) }
        val started = dev.createBond()
        L.i("badge: pair: createBond=$started")
        val end = System.currentTimeMillis() + timeoutMs
        // BONDING starts within a moment of createBond and lasts until the user accepts or it fails.
        delay(3_000)
        while (dev.bondState == BluetoothDevice.BOND_BONDING && System.currentTimeMillis() < end) delay(250)
        L.i("badge: pair: bond state after ${dev.bondState}")
        if (dev.bondState == BluetoothDevice.BOND_BONDED) discoverAudioServices(dev)
        return dev.bondState
    }

    /**
     * A bond made over BLE leaves Android without the badge's classic services, so Settings says
     * "No profiles" and cannot connect audio. A classic SDP query lists A2DP (110B) and HFP (111E).
     */
    private suspend fun discoverAudioServices(dev: BluetoothDevice) {
        L.i("badge: sdp: uuids before ${dev.uuids?.joinToString { it.uuid.toString().substring(4, 8) }}")
        L.i("badge: sdp: fetchUuidsWithSdp=${dev.fetchUuidsWithSdp()}")
        repeat(40) {
            delay(250)
            val u = dev.uuids?.map { it.uuid.toString().substring(4, 8) }.orEmpty()
            if ("110b" in u || "111e" in u) { L.i("badge: sdp: uuids $u"); return }
        }
        L.w("badge: sdp: no audio services found: ${dev.uuids?.joinToString { it.uuid.toString().substring(4, 8) }}")
    }

    /**
     * Experiment (docs/zrun-protocol.md section 13): ask Android to connect the badge's A2DP (2)
     * and HFP (1) profiles from the phone side, the way ZRun does: BluetoothProfile.connect via
     * reflection. Logs each profile's state and whether the call is allowed for this app.
     */
    private var nudge: Job? = null

    /**
     * The badge normally connects its speaker (A2DP) itself within ~1-2.5 s of opening its chat screen,
     * but on the device it sometimes took 5.5 s or never came (2026-12-01). Like ZRun's "reconnect
     * classic profiles", ask from the phone if it isn't up 2.5 s after the screen opened.
     */
    private fun nudgeSpeakerLater() {
        nudge?.cancel()
        nudge = scope.launch {
            delay(SPEAKER_NUDGE_AFTER_MS)
            if (!chatOpen || _a2dp.value || !_ready.value) return@launch
            L.i("badge: speaker link not up ${SPEAKER_NUDGE_AFTER_MS} ms after the chat screen opened, asking for it")
            runCatching { connectA2dp() }.onFailure { L.w("badge: speaker nudge failed", it) }
        }
    }

    /** Phone-initiated A2DP connect (reflection; allowed for A2DP, docs/zrun-protocol.md 13). */
    private suspend fun connectA2dp() {
        val mac = prefs.getString("mac", null) ?: return
        val dev = adapter().getRemoteDevice(mac)
        val proxy = CompletableDeferred<android.bluetooth.BluetoothProfile>()
        adapter().getProfileProxy(context, object : android.bluetooth.BluetoothProfile.ServiceListener {
            override fun onServiceConnected(p: Int, bp: android.bluetooth.BluetoothProfile) { proxy.complete(bp) }
            override fun onServiceDisconnected(p: Int) {}
        }, android.bluetooth.BluetoothProfile.A2DP)
        val bp = withTimeoutOrNull(2_000) { proxy.await() } ?: return
        try {
            val r = runCatching { bp.javaClass.getMethod("connect", BluetoothDevice::class.java).invoke(bp, dev) }
            L.i("badge: speaker connect -> ${r.getOrNull()} ${r.exceptionOrNull()?.let { (it.cause ?: it).toString() } ?: ""}")
        } finally {
            adapter().closeProfileProxy(android.bluetooth.BluetoothProfile.A2DP, bp)
        }
    }

    /** True once Android actually routes media audio to the badge (output device type 8, A2DP). */
    fun mediaOnBadge(): Boolean = route(android.media.AudioAttributes.USAGE_MEDIA).split(",").firstOrNull()?.trim()?.startsWith("8:") == true

    suspend fun connectAudioProfiles() {
        val mac = prefs.getString("mac", null) ?: return L.w("badge: audio: address unknown")
        val dev = adapter().getRemoteDevice(mac)
        for (profile in listOf(android.bluetooth.BluetoothProfile.A2DP, android.bluetooth.BluetoothProfile.HEADSET)) {
            val proxy = CompletableDeferred<android.bluetooth.BluetoothProfile>()
            adapter().getProfileProxy(context, object : android.bluetooth.BluetoothProfile.ServiceListener {
                override fun onServiceConnected(p: Int, bp: android.bluetooth.BluetoothProfile) { proxy.complete(bp) }
                override fun onServiceDisconnected(p: Int) {}
            }, profile)
            val bp = withTimeoutOrNull(3_000) { proxy.await() } ?: continue
            try {
                L.i("badge: audio: profile $profile state before ${bp.getConnectionState(dev)}")
                val r = runCatching { bp.javaClass.getMethod("connect", BluetoothDevice::class.java).invoke(bp, dev) }
                L.i("badge: audio: profile $profile connect -> ${r.getOrNull()} ${r.exceptionOrNull()?.let { (it.cause ?: it).toString() } ?: ""}")
                delay(4_000)
                L.i("badge: audio: profile $profile state after ${bp.getConnectionState(dev)}")
            } finally {
                adapter().closeProfileProxy(profile, bp)
            }
        }
    }

    // ---------- screen ----------

    /**
     * Shows a JPEG (at the badge's picture size) through camera-preview mode. With
     * [closeChat] false an open chat screen is not closed first (experiment: does the badge keep
     * its A2DP speaker when camera mode replaces the chat screen?).
     */
    suspend fun showFrame(jpeg: ByteArray, closeChat: Boolean = true, stillWanted: () -> Boolean = { true }): Boolean = ops.withLock {
        // A frame can wait here for a whole mic session; by then the conversation may have moved
        // on, and sending it would close the badge's chat screen (and its speaker) mid-session.
        if (!stillWanted()) {
            L.i("badge: frame dropped, no longer wanted")
            return@withLock false
        }
        frameFile.parentFile?.mkdirs()
        frameFile.writeBytes(jpeg)
        for (attempt in 1..2) {
            if (attempt > 1 && !stillWanted()) return@withLock false
            val q = qx
            if (!_ready.value || q == null) return@withLock false
            if (chatOpen && closeChat) setChatLocked(q, false)
            if (!cameraOpen) {
                q.send(Qx.CAMERA, byteArrayOf(Qx.CAMERA_OPEN.toByte()))
                q.send(Qx.FILE_STATE, byteArrayOf(1))
                cameraOpen = true
                cameraOpenedAt = System.currentTimeMillis()
                // The badge ignores RCSP transfers while it is still switching into camera mode
                // (NotifyPrepareEnv timed out when sent 0.4 s after opening, 2026-11-30).
                delay(CAMERA_SETTLE_MS)
            }
            val t0 = System.currentTimeMillis()
            val ok = q.sendAndAck(Qx.FILE_TYPE, byteArrayOf(Qx.FILE_IMAGE_CAPTURE.toByte())) == 0 && jl.pushFile(frameFile.absolutePath)
            L.i("badge: frame ${jpeg.size} B ok=$ok in ${System.currentTimeMillis() - t0} ms (attempt $attempt)")
            if (ok) return@withLock true
            cameraOpen = false
        }
        false
    }

    private companion object {
        const val UPLOAD_SETTLE_MS = 1_000L
        const val CAMERA_ECHO_MS = 1_500L
        const val SPEAKER_NUDGE_AFTER_MS = 2_500L
        const val BATTERY_MASK: Byte = 0x80.toByte() // tested 2026-12-01: only bit 0x80 brings 0x27
        const val BATTERY_POLL_MS = 5 * 60_000L
        const val CAMERA_SETTLE_MS = 1_200L
        const val MENU_CHAT_SETTLE_MS = 600L
        const val RECONNECT_FAST_MS = 300L

        /**
         * Which AI the badge's chat screen claims to be; it shows the name as the title.
         * 0 ChatGPT, 1 DeepSeek, 2 DouBao, 3 Qwen, 4 "AI Q&A", 5 "Spoken Language" (ZRun AiChatActivity).
         */
        const val AI_TYPE = 4
    }

    /**
     * Opens or closes the badge's own AI chat screen (0xE3 0x0F / 0x10). While it is open the
     * badge brings up its A2DP media-audio link (docs/zrun-protocol.md section 13.2). Opening it
     * leaves camera mode, so the next frame push re-opens camera mode.
     */
    suspend fun chatScreen(open: Boolean, aiType: Int = AI_TYPE, stillWanted: () -> Boolean = { true }) = ops.withLock {
        val q = qx ?: return@withLock
        if (!stillWanted()) return@withLock
        if (open != chatOpen) setChatLocked(q, open, aiType)
    }

    val isChatOpen: Boolean get() = chatOpen

    /** Caller holds [ops]. */
    private suspend fun setChatLocked(q: QxGatt, open: Boolean, aiType: Int = AI_TYPE) {
        val cmd = if (open) Qx.CHAT_SCREEN_OPEN else Qx.CHAT_SCREEN_CLOSE
        if (open) cameraOpen = false // the badge's "left camera mode" reply is not a press
        q.send(Qx.CHAT_OPST, byteArrayOf(cmd.toByte(), aiType.toByte()))
        if (open) nudgeSpeakerLater()
        chatOpen = open
        if (open) delay(400)
        L.i("badge: chat screen ${if (open) "open" else "closed"}")
    }

    /** Waits until the badge's A2DP is connected (it follows the chat screen by ~1-2.5 s). */
    suspend fun awaitA2dp(timeoutMs: Long): Boolean = withTimeoutOrNull(timeoutMs) { _a2dp.first { it } } ?: false

    /** Where Android sends audio of [usage] right now, for logs. */
    fun route(usage: Int): String = runCatching {
        (context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager)
            .getAudioDevicesForAttributes(android.media.AudioAttributes.Builder().setUsage(usage).build())
            .joinToString { "${it.type}:${it.productName}" }
    }.getOrDefault("?")

    private val files = dev.badgeassistant.badge.jl.BadgeFiles()

    /** Names of the files in the badge's own media folder (BAG), or null if unreadable. */
    suspend fun mediaNames(): List<String>? = ops.withLock { if (_ready.value) files.listMedia()?.map { it.name } else null }

    /**
     * Replaces everything in the badge's media folder with [data] (a JPEG or MJPEG AVI) as its
     * wallpaper: the badge plays it whenever nothing else is on screen. Returns the deleted names.
     */
    suspend fun replaceWallpaper(data: ByteArray, name: String): List<String>? {
        _uploading.value = true // pauses the avatar animator and chat keep-alive
        try {
            ops.withLock { } // let a frame push already under way finish
            delay(UPLOAD_SETTLE_MS)
            if (!_ready.value) return null
            // A listing right after another one can fail (JieLi browse 16386); after the badge's own
            // menu "trash" there may be no BAG folder at all. Retry once, then upload anyway: there's
            // nothing known to delete, and a failed listing must not block putting a video back.
            val old = ops.withLock { files.listMedia() }
                ?: run { delay(1_000); ops.withLock { files.listMedia() } }
                ?: emptyList<com.jieli.jl_filebrowse.bean.FileStruct>().also { L.w("badge: media folder unreadable, uploading without deleting") }
            L.i("badge: media folder has ${old.map { it.name }}")
            val deleted = ops.withLock { files.delete(old) }
            L.i("badge: deleted $deleted of ${old.size}")
            return if (setWallpaper(data, name)) old.map { it.name } else null
        } finally {
            _uploading.value = false
            _redraw.value++ // resume: redraw the avatar
        }
    }

    /**
     * Uploads [jpeg] as the badge's own wallpaper (file type BADGE, as ZRun's photo upload; stored
     * under the badge's BAG folder). The badge falls back to its wallpaper whenever nothing else
     * is on screen, e.g. right after its chat screen closes.
     */
    suspend fun setWallpaper(jpeg: ByteArray, name: String): Boolean {
        val (ack, ok) = pushTyped(jpeg, name, Qx.FILE_BADGE)
        L.i("badge: wallpaper $name ack=$ack ok=$ok")
        _redraw.value++ // the upload may replace our camera-preview frame on screen
        return ok
    }

    /**
     * Experiment: pushes [data] as file [name] with QX file type [fileType] (0xDC) without
     * changing the badge's screen mode. Returns (ack status, transfer ok).
     */
    suspend fun pushTyped(data: ByteArray, name: String, fileType: Int, preCommand: Pair<Int, ByteArray>? = null): Pair<Int?, Boolean> = ops.withLock {
        val q = qx ?: return@withLock null to false
        val f = File(context.cacheDir, "badge/$name").apply { parentFile?.mkdirs(); writeBytes(data) }
        preCommand?.let { (cmd, payload) -> q.send(cmd, payload) }
        val ack = q.sendAndAck(Qx.FILE_TYPE, byteArrayOf(fileType.toByte()))
        val ok = ack == 0 && jl.pushFile(f.absolutePath)
        L.i("badge: pushed $name type $fileType ack=$ack ok=$ok")
        ack to ok
    }

    /**
     * Drives the badge's chat screen like an AI conversation (docs/zrun-protocol.md section 8.6):
     * status 0xE3 {code} (1 listening, 2 recording done, 4 thinking, 5 question follows,
     * 7 answer follows), question text 0xE4, answer text 0xE5 (UTF-8).
     */
    suspend fun chatStatus(code: Int) { qx?.send(Qx.CHAT_OPST, byteArrayOf(code.toByte())) }
    suspend fun chatQuestion(text: String) { qx?.send(Qx.CHAT_QUESTION, text.toByteArray(Charsets.UTF_8), ackWanted = false) }
    suspend fun chatAnswer(text: String) { qx?.send(Qx.CHAT_ANSWER, text.toByteArray(Charsets.UTF_8), ackWanted = false) }

    // ---------- mic ----------

    private class Session(val startedByBadge: Boolean = false) {
        val pcm = Channel<ShortArray>(Channel.UNLIMITED)
        val started = CompletableDeferred<Unit>()
        val ended = CompletableDeferred<Unit>()
        var opus: OpusManager? = null
    }
    @Volatile private var session: Session? = null

    private fun onRecordState(s: RecordState) {
        val sess = session
        when (s.state) {
            RecordState.RECORD_STATE_START -> {
                if (sess == null) {
                    // The owner pressed the badge's own talk control: keep the recording as the next utterance.
                    L.i("badge: mic started by the badge (talk control), adopting it")
                    val adopted = Session(startedByBadge = true).also { session = it }
                    startDecoder(adopted)
                    adopted.started.complete(Unit)
                    _events.tryEmit(BadgeEvent.Talk)
                    return
                }
                startDecoder(sess)
                sess.started.complete(Unit)
            }
            RecordState.RECORD_STATE_WORKING -> s.voiceDataBlock?.let { session?.opus?.writeAudioStream(it) }
            RecordState.RECORD_STATE_IDLE -> session?.ended?.complete(Unit)
        }
    }

    private fun startDecoder(sess: Session) {
        sess.opus = runCatching { OpusManager() }.onFailure { L.w("badge: opus", it) }.getOrNull()?.also { m ->
            m.startDecodeStream(OpusOption().setHasHead(false).setSampleRate(16000).setChannel(1).setPacketSize(40),
                object : OnDecodeStreamCallback {
                    override fun onDecodeStream(pcm: ByteArray) { sess.pcm.trySend(Wav.pcmFromBytes(pcm)) }
                    override fun onStart() {}
                    override fun onComplete(path: String?) {}
                    override fun onError(code: Int, message: String?) { L.w("badge: opus error $code $message") }
                })
        }
    }

    private suspend fun stopStrayRecording() {
        val q = qx ?: return
        runCatching { q.send(Qx.CHAT_OPST, byteArrayOf(Qx.CHAT_MIC_STOP.toByte(), AI_TYPE.toByte())) }
        val dev = jl.op.connectedDevice ?: return
        if (jl.record.recordState.state != RecordState.RECORD_STATE_IDLE) {
            runCatching { jl.record.stopRecord(dev, RecordState.REASON_STOP, null) }
        }
    }

    /** A recording left running (cancelled turn, badge-started mic) blocks the next start. */
    private suspend fun resetRecorderIfBusy(q: QxGatt, t: Byte) {
        val state = jl.record.recordState.state
        if (state == RecordState.RECORD_STATE_IDLE) return
        L.w("badge: recorder busy (state $state), resetting")
        runCatching { q.send(Qx.CHAT_OPST, byteArrayOf(Qx.CHAT_MIC_STOP.toByte(), t)) }
        jl.op.connectedDevice?.let { dev -> runCatching { jl.record.stopRecord(dev, RecordState.REASON_STOP, null) } }
        withTimeoutOrNull(2_000) { while (jl.record.recordState.state != RecordState.RECORD_STATE_IDLE) delay(100) }
        L.i("badge: recorder state after reset ${jl.record.recordState.state}")
    }

    /** Opens the chat screen if needed and starts the badge mic for [sess]; false if it didn't start. */
    private suspend fun startMic(q: QxGatt, t: Byte, aiType: Int, sess: Session): Boolean {
        if (!chatOpen) setChatLocked(q, true, aiType)
        resetRecorderIfBusy(q, t)
        q.send(Qx.CHAT_OPST, byteArrayOf(Qx.CHAT_MIC_START.toByte(), t))
        if (withTimeoutOrNull(3_000) { sess.started.await() } != null) return true
        // The badge may still be recording from an earlier, aborted turn: then it streams audio
        // but sends no new "speech start". Stop it and start again once.
        L.w("badge: mic did not start, stopping the badge mic and retrying")
        q.send(Qx.CHAT_OPST, byteArrayOf(Qx.CHAT_MIC_STOP.toByte(), t))
        delay(1_000)
        q.send(Qx.CHAT_OPST, byteArrayOf(Qx.CHAT_MIC_START.toByte(), t))
        if (withTimeoutOrNull(3_000) { sess.started.await() } != null) return true
        L.w("badge: mic did not start after retry")
        q.send(Qx.CHAT_OPST, byteArrayOf(Qx.CHAT_MIC_STOP.toByte(), t))
        return false
    }

    /**
     * One badge mic session with silence detection off, for meetings: [onPcm] gets each chunk as it
     * arrives with the wall-clock ms of its first sample. Ends after [maxMs] or when the badge stops.
     * The badge's chat screen stays open on status 1 ("listening"). Returns false if the mic didn't start.
     */
    suspend fun stream(maxMs: Long, onPcm: (pcm: ShortArray, startWallMs: Long) -> Unit, aiType: Int = AI_TYPE): Boolean = ops.withLock {
        val q = qx
        if (!_ready.value || q == null) return@withLock false
        val t = aiType.toByte()
        val sess = Session().also { session = it }
        try {
            if (!startMic(q, t, aiType, sess)) return@withLock false
            q.send(Qx.CHAT_OPST, byteArrayOf(1)) // badge UI: listening
            val t0 = System.currentTimeMillis()
            while (System.currentTimeMillis() - t0 < maxMs) {
                if (sess.ended.isCompleted) { L.i("badge: mic stopped by the badge"); break }
                val chunk = withTimeoutOrNull(500) { sess.pcm.receive() } ?: continue
                onPcm(chunk, System.currentTimeMillis() - chunk.size / 16L)
            }
            q.send(Qx.CHAT_OPST, byteArrayOf(Qx.CHAT_MIC_STOP.toByte(), t))
            withTimeoutOrNull(3_000) { sess.ended.await() }
            q.send(Qx.CHAT_OPST, byteArrayOf(1))
            true
        } finally {
            if (sess.started.isCompleted && !sess.ended.isCompleted) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    runCatching { q.send(Qx.CHAT_OPST, byteArrayOf(Qx.CHAT_MIC_STOP.toByte(), t)) }
                }
            }
            sess.opus?.let { runCatching { it.stopDecodeStream(); it.release() } }
            session = null
        }
    }

    /**
     * Records one utterance from the badge mic: opens the badge's chat screen (which leaves
     * camera mode), starts the mic, stops at end of speech. Returns raw PCM (empty if nobody
     * spoke), or null if the mic could not be started.
     */
    suspend fun record(noSpeechTimeoutMs: Long, maxMs: Long = 20_000, aiType: Int = AI_TYPE, silenceMs: Long = 1_000): ShortArray? = ops.withLock {
        val q = qx
        if (!_ready.value || q == null) return@withLock null
        val t = aiType.toByte()
        val adopted = session?.takeIf { it.startedByBadge && !it.ended.isCompleted }
        val sess = adopted ?: Session().also { session = it }
        try {
            if (adopted != null) {
                L.i("badge: using the recording the badge started")
                chatOpen = true
            } else if (!startMic(q, t, aiType, sess)) {
                return@withLock null
            }
            q.send(Qx.CHAT_OPST, byteArrayOf(1)) // badge UI: listening
            val eos = EndOfSpeech(noSpeechTimeoutMs, silenceMs = silenceMs, maxMs = maxMs)
            val chunks = ArrayList<ShortArray>()
            var result = EndOfSpeech.Result.LISTENING
            val t0 = System.currentTimeMillis()
            while (result == EndOfSpeech.Result.LISTENING || result == EndOfSpeech.Result.SPEAKING) {
                if (sess.ended.isCompleted) { L.i("badge: mic stopped by the badge"); break }
                val chunk = withTimeoutOrNull(500) { sess.pcm.receive() } ?: if (System.currentTimeMillis() - t0 > maxMs + 2_000) break else continue
                chunks += chunk
                var i = 0
                while (i < chunk.size) {
                    result = eos.feed(chunk.copyOfRange(i, minOf(chunk.size, i + 320)))
                    i += 320
                }
            }
            L.i("badge: utterance end $result after ${System.currentTimeMillis() - t0} ms, noise=%.1f peak=%.1f dBFS".format(eos.noiseLevelDb, eos.peakDb))
            q.send(Qx.CHAT_OPST, byteArrayOf(Qx.CHAT_MIC_STOP.toByte(), t))
            withTimeoutOrNull(3_000) { sess.ended.await() }
            // Status 2 ("recording saved") makes the badge show "syncing" until text arrives; we
            // transcribe on the phone, so go straight to "thinking" instead.
            q.send(Qx.CHAT_OPST, byteArrayOf(4))
            if (!eos.sawSpeech) return@withLock ShortArray(0)
            val out = ShortArray(chunks.sumOf { it.size })
            var pos = 0
            chunks.forEach { it.copyInto(out, pos); pos += it.size }
            out
        } finally {
            // Cancelled mid-recording (e.g. a tap ended the conversation): still stop the badge mic.
            if (sess.started.isCompleted && !sess.ended.isCompleted) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    runCatching { q.send(Qx.CHAT_OPST, byteArrayOf(Qx.CHAT_MIC_STOP.toByte(), t)) }
                }
            }
            sess.opus?.let { runCatching { it.stopDecodeStream(); it.release() } }
            session = null
        }
    }
}
