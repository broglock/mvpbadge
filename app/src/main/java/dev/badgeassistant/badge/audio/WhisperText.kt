package dev.badgeassistant.badge.audio

import kotlin.math.log10
import kotlin.math.min
import kotlin.math.sqrt

/** Guards around whisper.cpp: is there speech to transcribe, and is the result real speech. */
object WhisperText {
    /** Above this, Whisper itself thinks the audio was not speech (it then tends to invent "Thank you."). */
    const val NO_SPEECH_LIMIT = 0.6f

    /** Real badge utterances had >= 280 ms of speech-level audio; a clip Whisper invented text for had 60 ms. */
    const val MIN_SPEECH_MS = 200

    private val tags = Regex("""\[[^\]]*]|\([^)]*\)|\*[^*]*\*""")

    /** Whole utterances Whisper is known to invent from silence or noise (subtitle-style training data). */
    private val inventions = setOf(
        "thanks for watching", "thank you for watching", "thanks for watching and see you next time",
        "please subscribe", "like and subscribe", "please like and subscribe", "subscribe to my channel",
        "subtitles by the amara org community", "you",
    )

    fun clean(raw: String, noSpeechProb: Float): String? {
        if (noSpeechProb > NO_SPEECH_LIMIT) return null
        val text = raw.replace(tags, " ").replace(Regex("\\s+"), " ").trim()
        if (text.none { it.isLetterOrDigit() }) return null
        val bare = text.lowercase().replace(Regex("[^a-z ]"), " ").replace(Regex("\\s+"), " ").trim()
        return text.takeIf { bare !in inventions }
    }

    fun hasSpeech(rawPcm: ShortArray): Boolean = speechMs(rawPcm) >= MIN_SPEECH_MS

    /**
     * Milliseconds of 20 ms frames more than 12 dB above the noise floor, on the badge's raw
     * (un-boosted) audio. The floor is the median frame level, capped at -75 dBFS.
     */
    fun speechMs(rawPcm: ShortArray): Int {
        val n = 320
        if (rawPcm.size < n) return 0
        val levels = (0 until rawPcm.size / n).map { f ->
            var sum = 0.0
            for (i in f * n until (f + 1) * n) sum += rawPcm[i].toDouble() * rawPcm[i]
            val rms = sqrt(sum / n)
            if (rms < 1.0) -100.0 else 20 * log10(rms / 32768.0)
        }
        val floor = min(levels.sorted()[levels.size / 2], -75.0)
        return levels.count { it > floor + 12 } * 20
    }
}
