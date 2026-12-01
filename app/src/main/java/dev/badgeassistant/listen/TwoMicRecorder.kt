package dev.badgeassistant.listen

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import dev.badgeassistant.android.L
import dev.badgeassistant.badge.RealBadge
import dev.badgeassistant.badge.audio.PcmRecognizer
import dev.badgeassistant.memory.Segment
import dev.badgeassistant.memory.Speaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * [LiveRecorder] on the phone mic, plus (MEETING) the badge mic for telling the owner apart: the
 * phone hears everyone, the badge mic hears mostly the owner (mic test, 2026-12-01). Both tracks are
 * kept on one timeline (sample index since start); every 2 s the closed turns are transcribed with
 * the on-device recognizer and emitted.
 */
class TwoMicRecorder(
    private val badge: RealBadge,
    private val asr: PcmRecognizer,
    private val scope: CoroutineScope,
) : LiveRecorder {
    private val _segments = MutableSharedFlow<Segment>(replay = 0, extraBufferCapacity = 64)
    override val segments: SharedFlow<Segment> = _segments

    private val lock = Any()
    private var phone = ShortArray(0)
    private var badgeTrack = ShortArray(0)
    private var phoneLen = 0
    private var base = 0                // samples before [base] have been dropped (already emitted)
    private var startWall = 0L
    private var mode = LiveMode.MEETING
    private var badgeHeard = false
    @Volatile private var lastSpeechWall = 0L
    @Volatile private var running = false
    private var phoneThread: Thread? = null
    private var badgeJob: Job? = null
    private var processJob: Job? = null
    private var aac: AacWriter? = null
    private val processing = Mutex()

    override fun start(mode: LiveMode, audioFile: File?) {
        stopNow()
        synchronized(lock) {
            this.mode = mode
            phone = ShortArray(SR * 60); badgeTrack = ShortArray(SR * 60); phoneLen = 0; base = 0; badgeHeard = false
        }
        startWall = System.currentTimeMillis()
        lastSpeechWall = startWall
        aac = audioFile?.let { runCatching { AacWriter(it) }.onFailure { e -> L.w("live: aac failed", e) }.getOrNull() }
        running = true
        phoneThread = Thread({ phoneLoop() }, "live-phone-mic").also { it.start() }
        if (mode == LiveMode.MEETING) badgeJob = scope.launch { badgeLoop() }
        processJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(PROCESS_EVERY_MS)
                process(closed = false)
            }
        }
        L.i("live: started $mode")
    }

    override fun heardSpeechWithin(ms: Long): Boolean = System.currentTimeMillis() - lastSpeechWall < ms

    override suspend fun stop() {
        if (!running) return
        stopNow()
        process(closed = true)
        aac?.close(); aac = null
        L.i("live: stopped")
    }

    private fun stopNow() {
        running = false
        processJob?.cancel(); processJob = null
        badgeJob?.cancel(); badgeJob = null
        phoneThread?.join(1_000); phoneThread = null
    }

    @SuppressLint("MissingPermission")
    private fun phoneLoop() {
        val min = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 4, FRAME * 4))
        if (rec.state != AudioRecord.STATE_INITIALIZED) { L.w("live: phone mic not available"); rec.release(); return }
        val buf = ShortArray(FRAME)
        rec.startRecording()
        try {
            while (running) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                val chunk = buf.copyOf(n)
                aac?.write(chunk)
                synchronized(lock) {
                    ensure(phoneLen + n)
                    chunk.copyInto(phone, phoneLen - base)
                    phoneLen += n
                }
            }
        } finally {
            rec.stop(); rec.release()
        }
    }

    private suspend fun badgeLoop() {
        while (running) {
            if (!badge.ready.value) { delay(1_000); continue }
            val ok = badge.stream(maxMs = BADGE_SESSION_MS, onPcm = { pcm, wall -> putBadge(pcm, wall) })
            if (!ok) delay(2_000)
        }
    }

    private fun putBadge(pcm: ShortArray, wall: Long) {
        synchronized(lock) {
            val at = ((wall - startWall) * SR / 1000).toInt()
            if (at + pcm.size <= base) return
            ensure(at + pcm.size)
            val from = maxOf(0, base - at)
            pcm.copyInto(badgeTrack, at - base + from, from, pcm.size)
            badgeHeard = true
        }
    }

    /** Grows both buffers so absolute sample [end] fits. Caller holds [lock]. */
    private fun ensure(end: Int) {
        val need = end - base
        if (need <= phone.size) return
        val size = maxOf(need, phone.size * 2)
        phone = phone.copyOf(size)
        badgeTrack = badgeTrack.copyOf(size)
    }

    private suspend fun process(closed: Boolean) = processing.withLock {
        val (p, b, from, useBadge) = synchronized(lock) {
            val len = phoneLen - base
            Quad(phone.copyOf(len), badgeTrack.copyOf(len), base, mode == LiveMode.MEETING && badgeHeard)
        }
        if (p.size < FRAME) return@withLock
        val pf = Levels.frameDb(p)
        val bf = if (useBadge) Levels.frameDb(b) else null
        noteSpeech(pf)
        val turns = TurnSplitter.split(pf, bf, closed)
        var consumedTo = -1
        for (t in turns) {
            val s = t.startFrame * FRAME
            val e = minOf(p.size, (t.endFrame + 1) * FRAME)
            val speaker = if (mode == LiveMode.TALK) Speaker.TALK else t.speaker
            val badgeSlice = b.copyOfRange(s, e)
            val pcm = if (speaker == Speaker.OWNER && badgeSlice.any { it.toInt() != 0 }) badgeSlice else p.copyOfRange(s, e)
            val text = runCatching { asr.recognize(pcm) }.getOrNull()?.trim()
            if (!text.isNullOrBlank()) {
                val t0 = startWall + (from + s) * 1000L / SR
                val t1 = startWall + (from + e) * 1000L / SR
                _segments.emit(Segment(speaker, text, t0, t1))
                lastSpeechWall = maxOf(lastSpeechWall, t1)
            }
            consumedTo = e
        }
        synchronized(lock) {
            val drop = when {
                consumedTo > 0 -> consumedTo
                // a long stretch with no closed turn: keep only the recent tail
                turns.isEmpty() && p.size > KEEP_QUIET_SAMPLES && pf.takeLast(TAIL_FRAMES).none { it > floorOf(pf) + TurnSplitter.SPEECH_ABOVE_DB } -> p.size - TAIL_FRAMES * FRAME
                else -> 0
            }
            if (drop > 0) {
                phone.copyInto(phone, 0, drop, phoneLen - base)
                badgeTrack.copyInto(badgeTrack, 0, drop, phoneLen - base)
                java.util.Arrays.fill(badgeTrack, phoneLen - base - drop, badgeTrack.size, 0)
                base += drop
            }
        }
    }

    /** Someone is speaking right now if any of the last second's frames is above the background. */
    private fun noteSpeech(frames: FloatArray) {
        if (frames.size < 10) return
        val floor = floorOf(frames)
        if (frames.takeLast(10).any { it > floor + TurnSplitter.SPEECH_ABOVE_DB }) lastSpeechWall = System.currentTimeMillis()
    }

    private fun floorOf(frames: FloatArray) = frames.sorted()[frames.size / 10]

    private data class Quad(val phone: ShortArray, val badge: ShortArray, val from: Int, val useBadge: Boolean)

    private companion object {
        const val SR = 16_000
        const val FRAME = SR * Levels.FRAME_MS / 1000
        const val PROCESS_EVERY_MS = 2_000L
        const val BADGE_SESSION_MS = 60_000L
        const val KEEP_QUIET_SAMPLES = SR * 30
        const val TAIL_FRAMES = 50
    }
}
