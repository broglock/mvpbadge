package dev.badgeassistant.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.badgeassistant.AssistantGraph
import dev.badgeassistant.android.L
import dev.badgeassistant.badge.audio.MicGain
import dev.badgeassistant.badge.audio.Wav
import dev.badgeassistant.core.AvatarState
import kotlinx.coroutines.launch
import dev.badgeassistant.core.Persona

/**
 * Debug builds only. Drive the app from the PC, e.g.
 * adb shell am broadcast -a dev.badgeassistant.ASK -p dev.badgeassistant --es text "Hello"
 */
class DebugHooksReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = AssistantGraph.get(context)
        val persona = when (intent.getStringExtra("persona")?.lowercase()) {
            "lili" -> Persona.LILI
            "leeroy" -> Persona.LEEROY
            else -> null
        }
        val text = intent.getStringExtra("text").orEmpty()
        L.i("debug hook: ${intent.action?.substringAfterLast('.')}")
        when (intent.action) {
            "dev.badgeassistant.ASK" -> graph.ask(text, persona)
            "dev.badgeassistant.SAY" -> graph.say(text)
            "dev.badgeassistant.LISTEN" -> graph.trigger(persona)
            "dev.badgeassistant.TAP" -> graph.badge.simulateTap()
            "dev.badgeassistant.CANCEL" -> graph.conversation.cancel()
            "dev.badgeassistant.INTRO" -> graph.playIntro()
            // adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.SCAN --es action start|stop
            // adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.WIFI_SCAN
            "dev.badgeassistant.WIFI_SCAN" -> graph.startWifiScan()
            // adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.TIMER --ei minutes 2 | --es action toggle|stop
            "dev.badgeassistant.TIMER" -> when (intent.getStringExtra("action")) {
                "toggle" -> graph.timerController.toggle()
                "stop" -> graph.timerController.stop()
                else -> graph.startTimer(intent.getIntExtra("minutes", 2))
            }
            "dev.badgeassistant.SCAN" -> if (intent.getStringExtra("action") == "stop") graph.stopScan() else graph.startScan()
            "dev.badgeassistant.STATE" ->
                L.i("STATE ${graph.conversation.persona.value.displayName} ${graph.conversation.state.value}")
            else -> badge(context, intent)
        }
    }

    /**
     * Real badge (docs/zrun-protocol.md). Examples:
     * adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.BADGE_CONNECT
     * adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.BADGE_FRAME --es state THINKING [--es persona leeroy]
     * adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.BADGE_FRAME --es state CALIBRATE
     * adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.BADGE_MIC [--ei timeout 6000]
     * adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.BADGE_ASR --es path <16 kHz wav on phone>
     * adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.BADGE_DISCONNECT
     */
    private fun badge(context: Context, intent: Intent) {
        val graph = AssistantGraph.get(context)
        val badge = graph.realBadge
        if (intent.action == "dev.badgeassistant.BADGE_CHATIMAGE") {
            // adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.BADGE_CHATIMAGE
            val mac = context.getSharedPreferences("real_badge", Context.MODE_PRIVATE).getString("mac", null) ?: "36:83:00:00:10:D3"
            graph.scope.launch { runCatching { SpeakerTest(context, mac).chatImageTest(graph.realBadge, graph.frames) }.onFailure { L.w("image test failed", it) } }
            return
        }
        if (intent.action == "dev.badgeassistant.BADGE_AVATARTALK") {
            // adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.BADGE_AVATARTALK
            val mac = context.getSharedPreferences("real_badge", Context.MODE_PRIVATE).getString("mac", null) ?: "36:83:00:00:10:D3"
            graph.scope.launch { runCatching { SpeakerTest(context, mac).avatarTalkTest(graph.realBadge, graph.frames) }.onFailure { L.w("avatar test failed", it) } }
            return
        }
        if (intent.action == "dev.badgeassistant.BADGE_CHATAUDIO") {
            // adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.BADGE_CHATAUDIO
            val mac = context.getSharedPreferences("real_badge", Context.MODE_PRIVATE).getString("mac", null) ?: "36:83:00:00:10:D3"
            graph.scope.launch { runCatching { SpeakerTest(context, mac).chatScreenTest(graph.realBadge) }.onFailure { L.w("chat audio test failed", it) } }
            return
        }
        if (intent.action == "dev.badgeassistant.LIVE_TEST") {
            // temporary: adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.LIVE_TEST --es mode meeting|talk --ei seconds 30
            graph.scope.launch {
                runCatching {
                    val talk = intent.getStringExtra("mode") == "talk"
                    val file = if (talk) java.io.File(context.getExternalFilesDir(null), "live-test.aac") else null
                    graph.pauseWakeWords()
                    val segs = graph.liveRecorder.start(if (talk) dev.badgeassistant.listen.LiveMode.TALK else dev.badgeassistant.listen.LiveMode.MEETING, file)
                    val job = launch { segs.collect { L.i("live: [${it.speaker}] ${it.text}") } }
                    kotlinx.coroutines.delay(intent.getIntExtra("seconds", 30) * 1000L)
                    graph.liveRecorder.stop()
                    job.cancel()
                    graph.resumeWakeWords()
                    L.i("live test done${file?.let { ", m4a ${it.length()} bytes" } ?: ""}")
                }.onFailure { L.w("live test failed", it) }
            }
            return
        }
        if (intent.action == "dev.badgeassistant.MIC_TEST") {
            // throwaway spike: adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.MIC_TEST --ei seconds 20 --es tag quiet
            graph.scope.launch {
                runCatching { MicTest(context, graph).run(intent.getIntExtra("seconds", 20), intent.getStringExtra("tag") ?: "test") }
                    .onFailure { L.w("mic test failed", it) }
            }
            return
        }
        if (intent.action == "dev.badgeassistant.BADGE_SPEAKERTEST") {
            // adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.BADGE_SPEAKERTEST [--ei wait 120]
            // Runs for minutes, so not inside goAsync (receivers are killed after ~1 min).
            val mac = context.getSharedPreferences("real_badge", Context.MODE_PRIVATE).getString("mac", null) ?: "36:83:00:00:10:D3"
            graph.scope.launch { runCatching { SpeakerTest(context, mac).run(intent.getIntExtra("wait", 120)) }.onFailure { L.w("speaker test failed", it) } }
            return
        }
        val pending = goAsync()
        graph.scope.launch {
            try {
                when (intent.action) {
                    "dev.badgeassistant.BADGE_CONNECT" -> badge.start()
                    "dev.badgeassistant.BADGE_DISCONNECT" -> badge.stop()
                    // adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.BADGE_MEDIA --es action list
                    // ... --es action replace --es path <jpg/avi on phone> --es name v_clip.avi
                    "dev.badgeassistant.BADGE_MEDIA" -> when (intent.getStringExtra("action")) {
                        "replace" -> {
                            val file = java.io.File(intent.getStringExtra("path").orEmpty())
                            val name = intent.getStringExtra("name") ?: file.name
                            L.i("debug: replaced ${badge.replaceWallpaper(file.readBytes(), name)} with $name (${file.length()} B)")
                        }
                        else -> L.i("debug: badge media ${badge.mediaNames()}")
                    }
                    // adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.BADGE_WALLPAPER [--es persona leeroy]
                    "dev.badgeassistant.BADGE_WALLPAPER" -> {
                        val persona = if (intent.getStringExtra("persona")?.lowercase() == "leeroy") Persona.LEEROY else Persona.LILI
                        val jpeg = graph.frames.frames(persona, AvatarState.IDLE).first()
                        L.i("debug: wallpaper ${persona.displayName} ok=${badge.setWallpaper(jpeg, "f_avatar_${persona.name.lowercase()}.jpg")}")
                    }
                    "dev.badgeassistant.BADGE_AUDIO" -> badge.connectAudioProfiles()
                    // adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.BADGE_QX --ei cmd 41 --es hex 02
                    "dev.badgeassistant.BADGE_QX" -> {
                        val hex = intent.getStringExtra("hex").orEmpty()
                        badge.sendQx(intent.getIntExtra("cmd", 0), hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
                    }
                    "dev.badgeassistant.BADGE_PAIR" -> L.i("debug: pair -> bond state ${badge.pairAudio()}")
                    "dev.badgeassistant.BADGE_FRAME" -> {
                        val state = intent.getStringExtra("state") ?: "IDLE"
                        val persona = if (intent.getStringExtra("persona")?.lowercase() == "leeroy") Persona.LEEROY else Persona.LILI
                        val w = badge.info?.pictureW ?: 368
                        val h = badge.info?.pictureH ?: 368
                        val jpeg = if (state == "CALIBRATE") graph.frames.calibration(w, h)
                            else graph.frames.jpeg(persona, AvatarState.valueOf(state), w, h)
                        L.i("debug: frame $state ok=${badge.showFrame(jpeg)}")
                    }
                    "dev.badgeassistant.BADGE_MIC" -> {
                        val pcm = badge.record(intent.getIntExtra("timeout", 6_000).toLong())
                        if (pcm == null) { L.i("debug: mic unavailable"); return@launch }
                        val dir = java.io.File(context.getExternalFilesDir(null), "badge")
                        val stamp = System.currentTimeMillis() / 1000
                        Wav.write(java.io.File(dir, "mic_${stamp}_raw.wav"), pcm)
                        val boosted = MicGain.boost(pcm)
                        Wav.write(java.io.File(dir, "mic_${stamp}_boosted.wav"), boosted)
                        L.i("debug: mic ${pcm.size / 16} ms, gain %.1f dB, heard '%s'".format(MicGain.gainDb(pcm), graph.badgeAsr.recognize(pcm)))
                    }
                    "dev.badgeassistant.BADGE_ASR" -> {
                        val bytes = java.io.File(intent.getStringExtra("path").orEmpty()).readBytes()
                        val pcm = Wav.pcmFromBytes(bytes.copyOfRange(44, bytes.size))
                        L.i("debug: asr '${graph.badgeAsr.recognize(pcm)}'")
                    }
                }
            } catch (t: Throwable) {
                L.w("debug: ${intent.action} failed", t)
            } finally {
                pending.finish()
            }
        }
    }
}
