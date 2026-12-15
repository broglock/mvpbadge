package dev.badgeassistant.timer

import dev.badgeassistant.android.L
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

enum class Phase { GREEN, AMBER, RED, TIMES_UP, OVERRUN }

data class TimerView(
    val remainingMs: Long,
    val overrunMs: Long,
    /** Share of the time left, 1 → 0. */
    val fraction: Float,
    val phase: Phase,
    val paused: Boolean,
    /** Five minutes of (unpaused) overrun have passed: the timer stops itself. */
    val finished: Boolean,
)

/**
 * A presenter's countdown (design 2026-12-02, speaker timer). Over 10 minutes: amber at 5:00 left, red at
 * 1:00; 10 minutes or less: amber at 2:00, red at 0:30. At zero "Time's up" for [TIMES_UP_MS], then the
 * overrun counts; it finishes [AUTO_STOP_MS] after zero. Paused time never counts.
 */
class SpeakerTimer(val totalMs: Long, private val startMs: Long) {
    private var pausedTotal = 0L
    private var pausedAt: Long? = null

    val paused: Boolean get() = pausedAt != null

    fun pause(nowMs: Long) { if (pausedAt == null) pausedAt = nowMs }

    fun resume(nowMs: Long) {
        pausedAt?.let { pausedTotal += nowMs - it }
        pausedAt = null
    }

    fun toggle(nowMs: Long) = if (paused) resume(nowMs) else pause(nowMs)

    private fun elapsed(nowMs: Long) = (nowMs - startMs) - pausedTotal - (pausedAt?.let { nowMs - it } ?: 0L)

    fun view(nowMs: Long): TimerView {
        val e = elapsed(nowMs).coerceAtLeast(0)
        val remaining = (totalMs - e).coerceAtLeast(0)
        val overrun = (e - totalMs).coerceAtLeast(0)
        val long = totalMs > 10 * MIN
        val phase = when {
            remaining == 0L -> if (overrun < TIMES_UP_MS) Phase.TIMES_UP else Phase.OVERRUN
            remaining <= (if (long) 1 * MIN else 30_000L) -> Phase.RED
            remaining <= (if (long) 5 * MIN else 2 * MIN) -> Phase.AMBER
            else -> Phase.GREEN
        }
        return TimerView(remaining, overrun, remaining.toFloat() / totalMs, phase, paused, overrun >= AUTO_STOP_MS)
    }

    companion object {
        const val MIN = 60_000L
        const val TIMES_UP_MS = 3_000L
        const val AUTO_STOP_MS = 5 * MIN
    }
}

/** Runs the speaker timer: vibration at amber, red and zero; stops itself 5 minutes after zero. */
class TimerController(
    private val scope: CoroutineScope,
    private val vibrate: (pulses: Int) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _timer = MutableStateFlow<SpeakerTimer?>(null)
    val timer: StateFlow<SpeakerTimer?> = _timer
    /** Bumped on pause/resume so the screens redraw at once. */
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes
    private var job: Job? = null

    fun start(minutes: Int) {
        if (minutes !in 1..120) return
        stop()
        val t = SpeakerTimer(minutes * SpeakerTimer.MIN, now())
        _timer.value = t
        L.i("timer: started for $minutes min")
        job = scope.launch {
            var last = t.view(now()).phase
            while (true) {
                delay(TICK_MS)
                val v = t.view(now())
                if (v.finished) { L.i("timer: stopped itself after the overrun"); break }
                if (v.phase != last) {
                    when (v.phase) {
                        Phase.AMBER -> vibrate(1)
                        Phase.RED -> vibrate(2)
                        Phase.TIMES_UP -> vibrate(3)
                        else -> {}
                    }
                    last = v.phase
                }
            }
            if (_timer.value === t) _timer.value = null
        }
    }

    fun toggle() {
        val t = _timer.value ?: return
        t.toggle(now())
        L.i("timer: ${if (t.paused) "paused" else "resumed"}")
        _changes.value++
    }

    fun stop() {
        job?.cancel()
        if (_timer.value != null) L.i("timer: stopped")
        _timer.value = null
    }

    private companion object {
        const val TICK_MS = 250L
    }
}
