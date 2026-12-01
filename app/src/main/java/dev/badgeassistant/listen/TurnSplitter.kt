package dev.badgeassistant.listen

import dev.badgeassistant.memory.Speaker

/** A stretch of speech, in [Levels] frames (inclusive), and who was speaking. */
data class TurnSpan(val startFrame: Int, val endFrame: Int, val speaker: Speaker)

/**
 * Splits a conversation into turns from two level tracks on one timeline. The phone mic hears
 * everyone, so it decides where speech is; the badge mic (on the owner's chest) decides who: a turn
 * where the badge is clearly above its background is the owner's (mic test, 2026-12-01).
 *
 * Badge frames with no audio (NaN: the stream started late, restarted, or hasn't arrived yet) are
 * left out of the badge's background level and of the vote; a turn the badge mostly didn't cover
 * is UNCLEAR rather than guessed.
 */
object TurnSplitter {
    const val SPEECH_ABOVE_DB = 8f
    const val OWNER_ABOVE_DB = 12f
    const val CLOSE_AFTER_FRAMES = 7      // 700 ms of quiet ends a turn
    const val MIN_FRAMES = 3              // shorter blips are dropped
    const val MAX_FRAMES = 250            // 25 s, Whisper's comfortable window

    fun split(phone: FloatArray, badge: FloatArray?, closed: Boolean = true): List<TurnSpan> {
        if (phone.isEmpty()) return emptyList()
        val speechAt = floor(phone) + SPEECH_ABOVE_DB
        val badgeFinite = badge?.filter { !it.isNaN() }.orEmpty()
        val ownerAt = if (badgeFinite.isEmpty()) null else floor(badgeFinite.toFloatArray()) + OWNER_ABOVE_DB
        val out = mutableListOf<TurnSpan>()
        var start = -1
        var last = -1
        for (i in phone.indices) {
            if (phone[i] > speechAt) {
                if (start < 0) start = i
                last = i
            } else if (start >= 0 && i - last >= CLOSE_AFTER_FRAMES) {
                emit(start, last, badge, ownerAt, out)
                start = -1
            }
        }
        if (start >= 0 && closed) emit(start, last, badge, ownerAt, out)
        return out
    }

    /** Share of frames s..e that have badge audio. */
    fun coverage(badge: FloatArray?, s: Int, e: Int): Float {
        if (badge == null || e < s) return 0f
        return (s..e).count { it < badge.size && !badge[it].isNaN() }.toFloat() / (e - s + 1)
    }

    private fun emit(start: Int, end: Int, badge: FloatArray?, ownerAt: Float?, out: MutableList<TurnSpan>) {
        if (end - start + 1 < MIN_FRAMES) return
        var s = start
        while (s <= end) {
            val e = minOf(end, s + MAX_FRAMES - 1)
            out += TurnSpan(s, e, speaker(s, e, badge, ownerAt))
            s = e + 1
        }
    }

    private fun speaker(s: Int, e: Int, badge: FloatArray?, ownerAt: Float?): Speaker {
        if (badge == null || ownerAt == null) return Speaker.UNCLEAR
        val covered = (s..e).filter { it < badge.size && !badge[it].isNaN() }
        if (covered.size * 2 < e - s + 1) return Speaker.UNCLEAR
        val loud = covered.count { badge[it] > ownerAt }
        return if (loud * 2 >= covered.size) Speaker.OWNER else Speaker.OTHER
    }

    /** Background level: the 10th percentile. */
    private fun floor(track: FloatArray): Float = track.sorted()[track.size / 10]
}
