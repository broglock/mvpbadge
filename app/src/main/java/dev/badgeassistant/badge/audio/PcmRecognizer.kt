package dev.badgeassistant.badge.audio

import android.content.Context
import dev.badgeassistant.android.L
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.StorageService
import kotlin.coroutines.resume

/**
 * Speech-to-text for 16 kHz mono PCM that did not come from the phone mic (the badge mic).
 * Uses on-device Whisper when its model is bundled ([WhisperRecognizer]), otherwise Vosk with the
 * app's small English model. A larger Vosk model (en-us-0.22-lgraph) was measured and was no
 * better on badge audio, only slower (docs/zrun-protocol.md section 14).
 *
 * Android's SpeechRecognizer was tried first with EXTRA_AUDIO_SOURCE on the Pixel (2026-11-30):
 * the on-device recognizer returned NO_MATCH and the standard one error 2 for audio that Vosk
 * transcribed correctly, so it is not used (docs/zrun-protocol.md section 13).
 */
class PcmRecognizer(private val context: Context) {
    private val whisper = WhisperRecognizer(context)
    private var model: Model? = null
    private val lock = Mutex()

    /** Loads the model ahead of the first utterance (it takes a second or two). */
    suspend fun warmUp() {
        lock.withLock {
            if (whisper.available) withContext(Dispatchers.Default) { whisper.load() } else loadModel()
        }
    }

    /** [pcm] is the badge's raw audio; both recognizers boost it ([MicGain]) themselves. */
    suspend fun recognize(pcm: ShortArray): String? = lock.withLock {
        if (pcm.isEmpty()) return@withLock null
        // Whisper's "no speech" stands: falling back to Vosk would only turn noise into words.
        if (whisper.available && withContext(Dispatchers.Default) { whisper.load() }) return@withLock whisper.recognize(pcm)
        val m = loadModel() ?: return@withLock null
        withContext(Dispatchers.Default) {
            runCatching {
                val boosted = MicGain.boost(pcm)
                Recognizer(m, 16000f).use { r ->
                    r.acceptWaveForm(boosted, boosted.size)
                    JSONObject(r.finalResult).optString("text")
                }
            }.onFailure { L.w("pcm asr failed", it) }.getOrNull()?.trim()?.ifBlank { null }
        }
    }

    private suspend fun loadModel(): Model? = model ?: suspendCancellableCoroutine<Model?> { cont ->
        StorageService.unpack(context, "model-en-us", "model",
            { cont.resume(it) },
            { L.w("pcm asr: model failed", it); cont.resume(null) })
    }?.also { model = it }
}
