package dev.badgeassistant.android

import android.content.Context
import dev.badgeassistant.core.Persona
import dev.badgeassistant.core.WakeMatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService

/** On-device wake words with Vosk, restricted to a tiny grammar of the persona names. */
class VoskWakeWords(private val context: Context) : WakeWords {
    private val _detections = MutableSharedFlow<Persona>(extraBufferCapacity = 4)
    override val detections: SharedFlow<Persona> = _detections.asSharedFlow()

    private var model: Model? = null
    private var service: SpeechService? = null
    private var wanted = false

    @Synchronized
    override fun start() {
        wanted = true
        if (model != null) { listen(); return }
        StorageService.unpack(context, "model-en-us", "model",
            { m -> synchronized(this) { model = m; if (wanted) listen() } },
            { e -> L.w("wake words: model failed", e) })
    }

    @Synchronized
    override fun pause() {
        wanted = false
        release()
    }

    @Synchronized
    override fun resume() {
        wanted = true
        if (model != null) listen()
    }

    @Synchronized
    override fun stop() {
        pause()
        model?.close()
        model = null
    }

    private fun listen() {
        if (service != null) return
        val m = model ?: return
        try {
            val recognizer = Recognizer(m, SAMPLE_RATE, GRAMMAR)
            service = SpeechService(recognizer, SAMPLE_RATE).also { it.startListening(listener) }
            L.i("wake words listening")
        } catch (e: Exception) {
            L.w("wake words: mic unavailable", e)
            service = null
        }
    }

    private fun release() {
        service?.let {
            it.stop()
            it.shutdown()
            L.i("wake words paused")
        }
        service = null
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResult(hypothesis: String?) {}
        override fun onResult(hypothesis: String?) = handle(hypothesis)
        override fun onFinalResult(hypothesis: String?) = handle(hypothesis)
        override fun onError(exception: Exception?) { L.w("wake words error", exception) }
        override fun onTimeout() {}
    }

    private fun handle(hypothesis: String?) {
        val text = hypothesis?.let { runCatching { JSONObject(it).optString("text") }.getOrNull() } ?: return
        val persona = WakeMatcher.match(text) ?: return
        L.i("wake word: $text -> ${persona.displayName}")
        _detections.tryEmit(persona)
    }

    private companion object {
        const val SAMPLE_RATE = 16000f
        const val GRAMMAR = """["lily", "leeroy", "leroy", "[unk]"]"""
    }
}
