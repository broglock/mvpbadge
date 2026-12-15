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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * [LiveRecorder] on the phone mic, plus (MEETING) the badge mic for telling the owner apart: the
 * phone hears everyone, the badge mic hears mostly the owner (mic test, 2026-12-01). Both tracks
 * share one timeline (sample index since start). Every 2 s the closed turns are transcribed with
 * the on-device recognizer and sent out.
 *
 * Badge audio is laid down back to back from an anchor taken at each session's first chunk (not by
 * arrival time, which jitters with the main thread), and frames it never covered are marked so the
 * speaker vote ignores them.
 */
class TwoMicRecorder(
    private val badge: RealBadge,
    private val asr: PcmRecognizer,
    private val scope: CoroutineScope,
) : LiveRecorder {
    private val _failed = MutableStateFlow<String?>(null)
    override val failed: StateFlow<String?> = _failed

    private val lock = Any()
    private var phone = ShortArray(0)
    private var badgeTrack = ShortArray(0)
    private var covered = BooleanArray(0)   // per frame: badge audio was received for it
    private var phoneLen = 0                 // absolute sample index the phone track has reached
    private var base = 0                     // samples before [base] have been dropped (already emitted)
    private var startWall = 0L
    private var mode = LiveMode.MEETING
    private var badgeHeard = false
    private var badgeCursor = -1             // absolute sample index for the next badge chunk; -1 = re-anchor
    @Volatile private var lastSpeechWall = 0L
    @Volatile private var running = false
    private var phoneThread: Thread? = null
    private var badgeJob: Job? = null
    private var processJob: Job? = null
    @Volatile private var aac: AacWriter? = null
    private var out = Channel<Segment>(Channel.UNLIMITED)
    private val processing = Mutex()

    override fun start(mode: LiveMode, audioFile: File?): Flow<Segment> {
        stopNow()
        out = Channel(Channel.UNLIMITED)
        synchronized(lock) {
            this.mode = mode
            phone = ShortArray(SR * 60); badgeTrack = ShortArray(SR * 60); covered = BooleanArray(60_000 / Levels.FRAME_MS)
            phoneLen = 0; base = 0; badgeHeard = false; badgeCursor = -1
        }
        _failed.value = null
        startWall = System.currentTimeMillis()
        lastSpeechWall = startWall
        aac = audioFile?.let { runCatching { AacWriter(it) }.onFailure { e -> L.w("live: audio file failed", e) }.getOrNull() }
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
        return out.receiveAsFlow()
    }

    override fun heardSpeechWithin(ms: Long): Boolean = System.currentTimeMillis() - lastSpeechWall < ms

    override suspend fun stop() {
        if (!running) { out.close(); return }
        stopNow()
        runCatching { process(closed = true) }.onFailure { L.w("live: last turn failed", it) }
        aac?.close(); aac = null
        out.close()
        L.i("live: stopped")
    }

    private fun stopNow() {
        running = false
        processJob?.cancel(); processJob = null
        badgeJob?.cancel(); badgeJob = null
        phoneThread?.join(1_500); phoneThread = null
    }

    @SuppressLint("MissingPermission")
    private fun phoneLoop() {
        val rec = try {
            val min = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 4, FRAME * 4))
                .also { if (it.state != AudioRecord.STATE_INITIALIZED) { it.release(); throw IllegalStateException("not initialised") } }
        } catch (e: Throwable) {
            L.w("live: phone mic unavailable", e)
            _failed.value = "The phone mic isn't available."
            return
        }
        val buf = ShortArray(FRAME)
        var first = true
        try {
            rec.startRecording()
            while (running) {
                val n = rec.read(buf, 0, buf.size)
                if (n < 0) { // ERROR_DEAD_OBJECT / ERROR_INVALID_OPERATION: the audio server went away
                    L.w("live: phone mic read error $n")
                    _failed.value = "The phone mic stopped."
                    break
                }
                if (n == 0) { Thread.sleep(10); continue }
                val chunk = buf.copyOf(n)
                aac?.let { w ->
                    runCatching { w.write(chunk) }.onFailure { e -> L.w("live: audio file write failed, transcript only", e); runCatching { w.close() }; aac = null }
                }
                synchronized(lock) {
                    if (first) {
                        // anchor the phone track at when its first audio was captured
                        first = false
                        phoneLen = maxOf(0, ((System.currentTimeMillis() - startWall) * SR / 1000).toInt() - n)
                        ensure(phoneLen + n)
                    }
                    ensure(phoneLen + n)
                    chunk.copyInto(phone, phoneLen - base)
                    phoneLen += n
                }
            }
        } catch (e: Throwable) {
            L.w("live: phone mic failed", e)
            _failed.value = "The phone mic stopped."
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
    }

    private suspend fun badgeLoop() {
        while (running) {
            if (!badge.ready.value) { delay(1_000); continue }
            synchronized(lock) { badgeCursor = -1 } // each session gets its own anchor
            val ok = runCatching { badge.stream(maxMs = BADGE_SESSION_MS, onPcm = { pcm, wall -> putBadge(pcm, wall) }) }.getOrDefault(false)
            if (!ok) delay(2_000)
        }
    }

    private fun putBadge(pcm: ShortArray, wall: Long) {
        synchronized(lock) {
            val expected = ((wall - startWall) * SR / 1000).toInt()
            // Lay chunks back to back; re-anchor at a session start or if drift passes 300 ms.
            if (badgeCursor < 0 || kotlin.math.abs(expected - badgeCursor) > SR * 3 / 10) badgeCursor = expected
            val at = badgeCursor
            badgeCursor += pcm.size
            if (at + pcm.size <= base) return
            ensure(at + pcm.size)
            val from = maxOf(0, base - at)
            pcm.copyInto(badgeTrack, at - base + from, from, pcm.size)
            val f0 = (at + from - base) / FRAME
            val f1 = (at + pcm.size - base - 1) / FRAME
            for (f in f0..f1) covered[f] = true
            badgeHeard = true
        }
    }

    /** Grows the buffers so absolute sample [end] fits. Caller holds [lock]. */
    private fun ensure(end: Int) {
        val need = end - base
        if (need <= phone.size) return
        val size = maxOf(need, phone.size * 2)
        phone = phone.copyOf(size)
        badgeTrack = badgeTrack.copyOf(size)
        covered = covered.copyOf(size / FRAME + 1)
    }

    private suspend fun process(closed: Boolean) = processing.withLock {
        val snap = synchronized(lock) {
            val len = phoneLen - base
            Snapshot(phone.copyOf(len), badgeTrack.copyOf(len), covered.copyOf(len / FRAME), base, mode == LiveMode.MEETING && badgeHeard)
        }
        val p = snap.phone
        if (p.size < FRAME) return@withLock
        val pf = Levels.frameDb(p)
        val bf = if (snap.useBadge) Levels.frameDb(snap.badge).also { f -> for (i in f.indices) if (i >= snap.covered.size || !snap.covered[i]) f[i] = Float.NaN } else null
        noteSpeech(pf)
        val turns = TurnSplitter.split(pf, bf, closed)
        var consumedTo = -1
        for (t in turns) {
            val s = maxOf(0, (t.startFrame - PAD_FRAMES) * FRAME)
            val e = minOf(p.size, (t.endFrame + 1 + PAD_FRAMES) * FRAME)
            val speaker = if (mode == LiveMode.TALK) Speaker.TALK else t.speaker
            // The owner's words are clearer on the badge mic, but only if it really covered the turn.
            val useBadgeSlice = speaker == Speaker.OWNER && TurnSplitter.coverage(bf, t.startFrame, t.endFrame) >= 0.9f
            if (bf != null) {
                // tuning data: how far each mic rose above its own background during this turn
                val pRise = (t.startFrame..t.endFrame).map { pf[it] }.sorted().let { it[it.size / 2] } - floorOf(pf)
                val bVals = (t.startFrame..t.endFrame).map { bf[it] }.filter { !it.isNaN() }.sorted()
                val bFloor = bf.filter { !it.isNaN() }.sorted().let { if (it.isEmpty()) Float.NaN else it[it.size / 10] }
                val bRise = if (bVals.isEmpty()) Float.NaN else bVals[bVals.size / 2] - bFloor
                L.i("live: turn ${t.startFrame}-${t.endFrame} $speaker phoneRise=%.1f badgeRise=%.1f cover=%.2f".format(pRise, bRise, TurnSplitter.coverage(bf, t.startFrame, t.endFrame)))
            }
            val pcm = if (useBadgeSlice) snap.badge.copyOfRange(s, e) else p.copyOfRange(s, e)
            val text = runCatching { asr.recognize(pcm) }.getOrNull()?.trim()
            if (!text.isNullOrBlank()) {
                val t0 = startWall + (snap.from + t.startFrame * FRAME) * 1000L / SR
                val t1 = startWall + (snap.from + (t.endFrame + 1) * FRAME) * 1000L / SR
                out.trySend(Segment(speaker, text, t0, t1))
                lastSpeechWall = maxOf(lastSpeechWall, t1)
            }
            consumedTo = (t.endFrame + 1) * FRAME
        }
        synchronized(lock) {
            val drop = when {
                consumedTo > 0 -> consumedTo
                // a long stretch with no closed turn: keep only the recent tail
                turns.isEmpty() && p.size > KEEP_QUIET_SAMPLES && pf.takeLast(TAIL_FRAMES).none { it > floorOf(pf) + TurnSplitter.SPEECH_ABOVE_DB } -> p.size - TAIL_FRAMES * FRAME
                else -> 0
            }
            if (drop > 0) {
                val keep = phone.size - drop
                phone.copyInto(phone, 0, drop, phone.size); java.util.Arrays.fill(phone, keep, phone.size, 0)
                badgeTrack.copyInto(badgeTrack, 0, drop, badgeTrack.size); java.util.Arrays.fill(badgeTrack, keep, badgeTrack.size, 0)
                val df = drop / FRAME
                covered.copyInto(covered, 0, df, covered.size); java.util.Arrays.fill(covered, covered.size - df, covered.size, false)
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

    private class Snapshot(val phone: ShortArray, val badge: ShortArray, val covered: BooleanArray, val from: Int, val useBadge: Boolean)

    private companion object {
        const val SR = 16_000
        const val FRAME = SR * Levels.FRAME_MS / 1000
        const val PAD_FRAMES = 2                 // 200 ms either side of a turn
        const val PROCESS_EVERY_MS = 2_000L
        const val BADGE_SESSION_MS = 30_000L        // the E87 stops a mic session itself after about 30 s (2026-12-01)
        const val KEEP_QUIET_SAMPLES = SR * 30
        const val TAIL_FRAMES = 50
    }
}
