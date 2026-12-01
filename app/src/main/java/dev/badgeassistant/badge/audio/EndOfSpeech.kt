package dev.badgeassistant.badge.audio

import kotlin.math.log10
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Energy-based end-of-speech detection on the badge's raw (un-boosted) 16 kHz PCM.
 * The badge's noise floor is very low (about -85 dBFS) and speech sits 20-40 dB above it
 * (docs/zrun-protocol.md section 11), so a noise-relative threshold works well.
 */
class EndOfSpeech(
    private val noSpeechTimeoutMs: Long,
    private val silenceMs: Long = 1_000,
    private val maxMs: Long = 20_000,
    private val aboveNoiseDb: Double = 12.0,
) {
    enum class Result { LISTENING, SPEAKING, DONE, NO_SPEECH, MAX_LENGTH }

    private var elapsedMs = 0L
    private var noiseDb = Double.NaN
    private val calibration = mutableListOf<Double>()
    private var heardSpeech = false
    private var quietMs = 0L
    private var speechMs = 0L
    /** Loudest frame so far (dBFS), for logs. */
    var peakDb = -120.0
        private set
    /** The background level used (dBFS), for logs. */
    val noiseLevelDb: Double get() = noiseDb

    /** Feed the next 20 ms (320 samples) or any chunk; returns where the utterance stands. */
    fun feed(pcm: ShortArray): Result {
        if (pcm.isEmpty()) return state()
        val ms = pcm.size * 1000L / 16000
        elapsedMs += ms
        val db = dbfs(pcm)
        if (db > peakDb) peakDb = db
        if (noiseDb.isNaN()) {
            calibration += db
            if (calibration.size >= 10) noiseDb = min(calibration.sorted()[calibration.size / 2], -75.0)
        }
        val threshold = (if (noiseDb.isNaN()) -85.0 else noiseDb) + aboveNoiseDb
        if (db > threshold) {
            speechMs += ms
            // A click (e.g. the badge speaker connecting, ~180 ms) is not speech; words with short gaps add up.
            if (speechMs >= MIN_SPEECH_MS) heardSpeech = true
            quietMs = 0
        } else {
            quietMs += ms
            if (!heardSpeech && quietMs >= RESET_AFTER_QUIET_MS) speechMs = 0
        }
        return state()
    }

    private fun state(): Result = when {
        elapsedMs >= maxMs -> Result.MAX_LENGTH
        heardSpeech && quietMs >= silenceMs -> Result.DONE
        !heardSpeech && elapsedMs >= noSpeechTimeoutMs -> Result.NO_SPEECH
        heardSpeech -> Result.SPEAKING
        else -> Result.LISTENING
    }

    val sawSpeech: Boolean get() = heardSpeech

    private companion object {
        const val MIN_SPEECH_MS = 400L
        const val RESET_AFTER_QUIET_MS = 300L
    }

    private fun dbfs(pcm: ShortArray): Double {
        var sum = 0.0
        for (s in pcm) sum += s.toDouble() * s
        val rms = sqrt(sum / pcm.size)
        return if (rms < 1.0) -100.0 else 20 * log10(rms / 32768.0)
    }
}
