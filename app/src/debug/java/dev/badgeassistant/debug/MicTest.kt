package dev.badgeassistant.debug

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import dev.badgeassistant.AssistantGraph
import dev.badgeassistant.android.L
import dev.badgeassistant.badge.audio.MicGain
import dev.badgeassistant.badge.audio.Wav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * THROWAWAY spike for the "meet my friend" feature: records the badge mic and the phone mic at the
 * same time for a fixed window, saves both as 16 kHz WAVs in files/mictest/, and transcribes each
 * with the on-device Whisper so the two can be compared for picking up the other person.
 *
 * adb shell am broadcast -p dev.badgeassistant -a dev.badgeassistant.MIC_TEST [--ei seconds 20] [--es tag quiet]
 */
class MicTest(private val context: Context, private val graph: AssistantGraph) {
    suspend fun run(seconds: Int, tag: String) {
        val ms = seconds * 1000L
        val stamp = SimpleDateFormat("HHmmss", Locale.US).format(Date()) + "-" + tag
        val dir = File(context.getExternalFilesDir(null), "mictest").apply { mkdirs() }
        graph.pauseWakeWords()
        L.i("mictest $stamp: recording ${seconds}s on badge + phone")
        try {
            val (badgePcm, phonePcm) = coroutineScope {
                val b = async {
                    if (graph.realBadge.ready.value) {
                        val parts = ArrayList<ShortArray>()
                        val ok = graph.realBadge.stream(maxMs = ms, onPcm = { pcm, _ -> parts += pcm })
                        L.i("mictest: badge stream ok=$ok, ${parts.sumOf { it.size } / 16} ms of audio")
                        ShortArray(parts.sumOf { it.size }).also { out -> var p = 0; parts.forEach { it.copyInto(out, p); p += it.size } }
                    } else null
                }
                val p = async(Dispatchers.IO) { phone(ms) }
                b.await() to p.await()
            }
            report("badge", badgePcm, dir, stamp)
            report("phone", phonePcm, dir, stamp)
        } finally {
            graph.resumeWakeWords()
        }
    }

    private suspend fun report(which: String, pcm: ShortArray?, dir: File, stamp: String) {
        if (pcm == null || pcm.isEmpty()) {
            L.i("mictest $stamp $which: no audio")
            return
        }
        Wav.write(File(dir, "$stamp-$which.wav"), pcm)
        val boosted = MicGain.boost(pcm)
        Wav.write(File(dir, "$stamp-$which-boosted.wav"), boosted)
        val text = withContext(Dispatchers.Default) { graph.badgeAsr.recognize(boosted) }
        val line = "mictest $stamp $which: ${pcm.size / 16} ms, level ${"%.1f".format(levelDb(pcm))} dBFS, " +
            "gain ${"%.1f".format(MicGain.gainDb(pcm))} dB, text=\"${text ?: ""}\""
        L.i(line)
        File(dir, "$stamp-$which.txt").writeText(line + "\n")
    }

    @SuppressLint("MissingPermission")
    private fun phone(ms: Long): ShortArray? {
        val rate = 16_000
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 4)
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            L.w("mictest: phone AudioRecord not initialised"); rec.release(); return null
        }
        val out = ShortArray((rate * ms / 1000).toInt())
        var got = 0
        rec.startRecording()
        try {
            while (got < out.size) {
                val n = rec.read(out, got, minOf(1600, out.size - got))
                if (n <= 0) break
                got += n
            }
        } finally {
            rec.stop(); rec.release()
        }
        return out.copyOf(got)
    }

    private fun levelDb(pcm: ShortArray): Double {
        var sum = 0.0
        for (s in pcm) sum += s.toDouble() * s
        val rms = sqrt(sum / pcm.size)
        return 20 * log10((rms / 32768.0).coerceAtLeast(1e-9))
    }
}
