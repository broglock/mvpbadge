package dev.badgeassistant.badge.audio

import android.content.Context
import dev.badgeassistant.android.L
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** JNI entry points in libbadgewhisper.so (app/src/main/cpp). */
internal object WhisperNative {
    val loaded: Boolean = runCatching { System.loadLibrary("badgewhisper") }
        .onFailure { L.w("whisper: native library missing", it) }.isSuccess

    external fun init(modelPath: String): Long
    external fun transcribe(handle: Long, samples: FloatArray, threads: Int): String?
    external fun lastNoSpeechProb(): Float
    external fun free(handle: Long)
}

/**
 * On-device Whisper (whisper.cpp, model ggml-base.en q5_1) for badge-mic audio. On the day's badge
 * recordings it beat Vosk clearly ("tell me a joke" instead of "tell me a drink"); see
 * docs/zrun-protocol.md section 14. The model ships in assets/whisper (tools/fetch-whisper-model.ps1)
 * and is copied to app storage once, because whisper.cpp loads from a file path.
 */
class WhisperRecognizer(private val context: Context) {
    private var handle = 0L

    val available: Boolean get() = WhisperNative.loaded && hasModelAsset()

    private fun hasModelAsset() = runCatching { context.assets.open(ASSET).close() }.isSuccess

    /** Loads the model (copying it out of the APK the first time). Returns false if unavailable. */
    @Synchronized
    fun load(): Boolean {
        if (handle != 0L) return true
        if (!available) return false
        val file = File(context.filesDir, "whisper/${ASSET.substringAfterLast('/')}")
        val size = context.assets.openFd(ASSET).use { it.length }
        if (!file.exists() || file.length() != size) {
            file.parentFile?.mkdirs()
            context.assets.open(ASSET).use { input -> file.outputStream().use { input.copyTo(it) } }
        }
        val t0 = System.currentTimeMillis()
        handle = WhisperNative.init(file.absolutePath)
        L.i("whisper: model ${if (handle != 0L) "loaded" else "FAILED"} in ${System.currentTimeMillis() - t0} ms")
        return handle != 0L
    }

    /** Raw (un-boosted) 16 kHz mono badge PCM to text, or null for "no speech". */
    suspend fun recognize(pcm: ShortArray): String? = withContext(Dispatchers.Default) {
        if (!load()) return@withContext null
        val speech = WhisperText.speechMs(pcm)
        if (speech < WhisperText.MIN_SPEECH_MS) {
            L.i("whisper: only $speech ms of speech, not transcribing")
            return@withContext null
        }
        // Whisper on the raw, very quiet audio did worse on the phone ("Test game." for "Testing."),
        // so it gets the same boost as before; the speech check above uses the raw level.
        val boosted = MicGain.boost(pcm)
        val samples = FloatArray(boosted.size) { boosted[it] / 32768f }
        val raw = synchronized(this@WhisperRecognizer) { WhisperNative.transcribe(handle, samples, THREADS) } ?: return@withContext null
        val noSpeech = WhisperNative.lastNoSpeechProb()
        WhisperText.clean(raw, noSpeech).also { L.i("whisper: '${raw.trim()}' no-speech=%.2f -> ${it ?: "<nothing>"}".format(noSpeech)) }
    }

    private companion object {
        const val ASSET = "whisper/ggml-base.en-q5_1.bin"
        const val THREADS = 4
    }
}
