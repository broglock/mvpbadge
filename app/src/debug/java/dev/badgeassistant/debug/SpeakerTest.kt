package dev.badgeassistant.debug

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dev.badgeassistant.android.L
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Debug-only experiment (docs/zrun-protocol.md section 13): can the badge's speaker play our
 * speech over classic Bluetooth, and does active audio keep the badge's classic link up?
 *
 * Waits for the badge to connect hands-free (after a badge restart), then speaks through
 * hands-free (SCO) for ~25 s, then asks for A2DP and speaks through media audio.
 * Every classic event for the badge is logged with a "speaker:" prefix.
 */
@SuppressLint("MissingPermission")
class SpeakerTest(private val context: Context, private val mac: String) {
    private val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val device: BluetoothDevice = adapter.getRemoteDevice(mac)
    private val t0 = System.currentTimeMillis()
    private fun log(s: String) = L.i("speaker: +%.1fs %s".format((System.currentTimeMillis() - t0) / 1000.0, s))

    @Volatile private var hfpConnected = false
    @Volatile private var aclUp = false
    @Volatile private var a2dpConnected = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            if (d?.address != mac) return
            val st = i.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
            when (i.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> { aclUp = true; log("ACL connected (transport ${i.getIntExtra(BluetoothDevice.EXTRA_TRANSPORT, -1)})") }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> { aclUp = false; log("ACL disconnected (transport ${i.getIntExtra(BluetoothDevice.EXTRA_TRANSPORT, -1)})") }
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> { hfpConnected = st == BluetoothProfile.STATE_CONNECTED; log("HFP state $st") }
                BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED -> log("HFP audio (SCO) state $st")
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> { a2dpConnected = st == BluetoothProfile.STATE_CONNECTED; log("A2DP state $st") }
                BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED -> log("A2DP playing state $st")
            }
        }
    }

    suspend fun run(waitSeconds: Int) {
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED); addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED); addAction(BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED); addAction(BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED)
        }
        context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        try {
            hfpConnected = profileState(BluetoothProfile.HEADSET) == BluetoothProfile.STATE_CONNECTED
            a2dpConnected = profileState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED
            aclUp = hfpConnected
            log("already: HFP connected=$hfpConnected, A2DP connected=$a2dpConnected")
            log("waiting up to ${waitSeconds}s for the badge's hands-free connection: restart the badge now")
            val got = withTimeoutOrNull(waitSeconds * 1000L) { while (!hfpConnected) delay(100) } != null
            if (!got) { log("no hands-free connection, giving up"); return }
            hfpTest()
            a2dpTest()
            log("done; watching 20 s more")
            delay(20_000)
        } finally {
            context.unregisterReceiver(receiver)
            audio.clearCommunicationDevice()
            audio.mode = AudioManager.MODE_NORMAL
        }
    }

    /** Opens the badge's chat screen, waits for the badge's own A2DP, speaks as media, closes it. */
    suspend fun chatScreenTest(badge: dev.badgeassistant.badge.RealBadge) {
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED); addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED); addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED)
        }
        context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        try {
            a2dpConnected = profileState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED
            log("chat: A2DP connected before=$a2dpConnected; opening the badge chat screen")
            badge.chatScreen(open = true)
            val up = withTimeoutOrNull(10_000) { while (!a2dpConnected) delay(100) } != null
            log("chat: A2DP connected=$up")
            if (up) {
                delay(800)
                val tts = newTts(AudioAttributes.USAGE_MEDIA)
                if (tts != null) {
                    badge.chatStatus(5)
                    badge.chatQuestion("Speaker test")
                    repeat(6) { n ->
                        val text = "Badge speaker test, number ${n + 1}. Can you hear me on the badge?"
                        badge.chatStatus(7)
                        badge.chatAnswer(text)
                        log("chat: sentence ${n + 1} goes to ${mediaRoute()} (a2dp=$a2dpConnected)")
                        speak(tts, text)
                    }
                    tts.shutdown()
                }
            }
            delay(1_000)
            log("chat: closing the chat screen")
            badge.chatScreen(open = false)
            delay(8_000)
            log("chat: done (a2dp=$a2dpConnected)")
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    /**
     * Test #1 (2026-11-30): avatar while the badge talks. Open the chat screen so the badge brings
     * up A2DP, then switch to camera mode WITHOUT closing the chat screen, and speak through the
     * badge while swapping TALKING / THINKING frames. Does A2DP survive camera mode?
     */
    suspend fun avatarTalkTest(badge: dev.badgeassistant.badge.RealBadge, frames: dev.badgeassistant.badge.AvatarFrames) {
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED); addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED); addAction(BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED)
        }
        context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        try {
            val w = badge.info?.pictureW ?: 368
            val h = badge.info?.pictureH ?: 368
            val talking = frames.jpeg(dev.badgeassistant.core.Persona.LILI, dev.badgeassistant.core.AvatarState.TALKING, w, h)
            val thinking = frames.jpeg(dev.badgeassistant.core.Persona.LILI, dev.badgeassistant.core.AvatarState.THINKING, w, h)
            a2dpConnected = profileState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED
            log("avatar: opening the chat screen to bring up the badge speaker")
            badge.chatScreen(true)
            badge.chatStatus(5); badge.chatQuestion("Avatar test")
            val up = withTimeoutOrNull(10_000) { while (!a2dpConnected) delay(100) } != null
            log("avatar: A2DP connected=$up")
            if (!up) return
            delay(500)
            log("avatar: switching to camera mode without closing the chat screen")
            val shown = badge.showFrame(talking, closeChat = false)
            log("avatar: first frame ok=$shown, A2DP=$a2dpConnected, route=${mediaRoute()}")
            val tts = newTts(AudioAttributes.USAGE_MEDIA) ?: return
            val frameLoop = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
                var n = 0
                while (true) {
                    val ok = badge.showFrame(if (n++ % 2 == 0) thinking else talking, closeChat = false)
                    log("avatar: frame $n ok=$ok A2DP=$a2dpConnected")
                    delay(800)
                }
            }
            repeat(6) { n ->
                log("avatar: sentence ${n + 1} via ${mediaRoute()} (A2DP=$a2dpConnected)")
                speak(tts, "Avatar test, number ${n + 1}. Is my face on the badge while you hear me?")
            }
            frameLoop.cancel()
            tts.shutdown()
            log("avatar: done speaking, A2DP=$a2dpConnected; closing the chat screen")
            badge.chatScreen(false)
            delay(5_000)
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    /**
     * Can our face appear while the badge's chat screen (and so its speaker) stays up?
     * A: AI image preview (file type 5, PNG, after AI-dial make status 3), as ZRun's AI image feature.
     * B: plain image preview (file type 2, JPEG). The badge speaks between steps so the owner can
     * hear whether its speaker is still connected.
     */
    suspend fun chatImageTest(badge: dev.badgeassistant.badge.RealBadge, frames: dev.badgeassistant.badge.AvatarFrames) {
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
        }
        context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        try {
            val w = badge.info?.pictureW ?: 368
            val h = badge.info?.pictureH ?: 368
            a2dpConnected = profileState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED
            badge.chatScreen(true)
            badge.chatStatus(5); badge.chatQuestion("Image test")
            val up = withTimeoutOrNull(10_000) { while (!a2dpConnected) delay(100) } != null
            log("image: A2DP connected=$up")
            if (!up) return
            val tts = newTts(AudioAttributes.USAGE_MEDIA) ?: return
            badge.chatStatus(7); badge.chatAnswer("Step A")
            speak(tts, "Step A. Sending my face as an A I image.")
            val stamp = java.text.SimpleDateFormat("HHmmss_SSS", java.util.Locale.US).format(java.util.Date())
            val a = badge.pushTyped(frames.png(dev.badgeassistant.core.Persona.LILI, dev.badgeassistant.core.AvatarState.TALKING, w, h),
                "ai_$stamp.png", 5, preCommand = 0xED to byteArrayOf(3))
            log("image: A (AI image, type 5) -> $a, A2DP=$a2dpConnected")
            delay(1_500)
            speak(tts, "Step A done. Can you see my face, and do you still hear me on the badge?")
            log("image: after A speech, A2DP=$a2dpConnected route=${mediaRoute()}")
            badge.chatStatus(7); badge.chatAnswer("Step B")
            speak(tts, "Step B. Sending my face as a picture.")
            val b = badge.pushTyped(frames.jpeg(dev.badgeassistant.core.Persona.LILI, dev.badgeassistant.core.AvatarState.THINKING, w, h),
                "preview.jpg", 2)
            log("image: B (image preview, type 2) -> $b, A2DP=$a2dpConnected")
            delay(1_500)
            speak(tts, "Step B done. Can you see my face now, and do you still hear me on the badge?")
            log("image: after B speech, A2DP=$a2dpConnected route=${mediaRoute()}")
            tts.shutdown()
            delay(4_000)
            badge.chatScreen(false)
            log("image: done")
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    private suspend fun hfpTest() {
        val sco = audio.availableCommunicationDevices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO && it.address.equals(mac, ignoreCase = true)
        }
        log("hands-free: SCO device ${sco?.productName} available=${sco != null}")
        if (sco == null) return
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        log("hands-free: setCommunicationDevice=${audio.setCommunicationDevice(sco)}")
        delay(1_500)
        val tts = newTts(AudioAttributes.USAGE_VOICE_COMMUNICATION) ?: return
        repeat(15) { n ->
            if (!aclUp && !hfpConnected) { log("hands-free: link gone after ${n} sentences"); return@repeat }
            speak(tts, "Hands free test, number ${n + 1}. This should come out of the badge.")
            log("hands-free: sentence ${n + 1} spoken (hfp=$hfpConnected)")
        }
        tts.shutdown()
        audio.clearCommunicationDevice()
        audio.mode = AudioManager.MODE_NORMAL
    }

    private suspend fun a2dpTest() {
        val proxy = CompletableDeferred<BluetoothProfile>()
        adapter.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(p: Int, bp: BluetoothProfile) { proxy.complete(bp) }
            override fun onServiceDisconnected(p: Int) {}
        }, BluetoothProfile.A2DP)
        val a2dp = withTimeoutOrNull(3_000) { proxy.await() } ?: return
        try {
            val r = runCatching { a2dp.javaClass.getMethod("connect", BluetoothDevice::class.java).invoke(a2dp, device) }
            log("media: A2DP connect -> ${r.getOrNull()} ${r.exceptionOrNull()?.let { it.cause ?: it } ?: ""}")
            val up = withTimeoutOrNull(12_000) { while (!a2dpConnected) delay(100) } != null
            log("media: A2DP connected=$up")
            if (!up) return
            val tts = newTts(AudioAttributes.USAGE_MEDIA) ?: return
            repeat(4) { n -> speak(tts, "Media audio test, number ${n + 1}."); log("media: sentence ${n + 1} spoken (a2dp=$a2dpConnected)") }
            tts.shutdown()
        } finally {
            adapter.closeProfileProxy(BluetoothProfile.A2DP, a2dp)
        }
    }

    /** Where Android sends media audio right now. */
    private fun mediaRoute(): String = runCatching {
        audio.getAudioDevicesForAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .joinToString { "${it.type}:${it.productName}" }
    }.getOrDefault("?")

    private suspend fun profileState(profile: Int): Int {
        val proxy = CompletableDeferred<BluetoothProfile>()
        adapter.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(p: Int, bp: BluetoothProfile) { proxy.complete(bp) }
            override fun onServiceDisconnected(p: Int) {}
        }, profile)
        val bp = withTimeoutOrNull(3_000) { proxy.await() } ?: return -1
        return bp.getConnectionState(device).also { adapter.closeProfileProxy(profile, bp) }
    }

    private suspend fun newTts(usage: Int): TextToSpeech? {
        val ready = CompletableDeferred<Boolean>()
        val tts = TextToSpeech(context) { ready.complete(it == TextToSpeech.SUCCESS) }
        if (withTimeoutOrNull(5_000) { ready.await() } != true) { log("tts not ready"); return null }
        tts.setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        return tts
    }

    private suspend fun speak(tts: TextToSpeech, text: String) {
        val done = CompletableDeferred<Unit>()
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {}
            override fun onDone(id: String) { done.complete(Unit) }
            @Deprecated("Deprecated in Java") override fun onError(id: String) { done.complete(Unit) }
        })
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "t${System.nanoTime()}")
        withTimeoutOrNull(10_000) { done.await() }
    }
}
