package dev.badgeassistant.android

import android.content.Context
import dev.badgeassistant.core.Persona
import dev.badgeassistant.core.WakeGate
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService

/** On-device wake words with Vosk, restricted to a tiny grammar of the persona names. */
class VoskWakeWords(
    private val context: Context,
    private val sensitivity: () -> dev.badgeassistant.core.WakeSensitivity,
) : WakeWords {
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
            val level = sensitivity()
            val recognizer = (if (level.namesOnly) Recognizer(m, SAMPLE_RATE, GRAMMAR) else Recognizer(m, SAMPLE_RATE))
                .apply { setWords(true) } // per-word confidence
            listeningAt = level
            service = SpeechService(recognizer, SAMPLE_RATE).also { it.startListening(listener) }
            L.i("wake words listening")
        } catch (e: Exception) {
            L.w("wake words: mic unavailable", e)
            service = null
        }
    }

    private var listeningAt: dev.badgeassistant.core.WakeSensitivity? = null
    private val debuggable = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** The sensitivity changed: names-only and free listening need different recognizers. */
    @Synchronized
    fun sensitivityChanged() {
        if (service != null && listeningAt?.namesOnly != sensitivity().namesOnly) {
            release()
            if (wanted) listen()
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
        val words = hypothesis?.let { WakeGate.words(it) } ?: return
        val heard = words.joinToString(" ") { "${it.word}(${"%.2f".format(it.conf)})" }
        if (!WakeGate.mentionsName(words)) {
            // Debug builds only: short phrases with no name, to see what "hey lili" is misheard as.
            if (debuggable && words.size in 1..4) L.i("wake words heard, no name: $heard")
            return
        }
        val level = sensitivity()
        val persona = WakeGate.accept(words, level)
        if (persona == null) {
            L.i("wake word rejected at ${level.label}: $heard")
            return
        }
        L.i("wake word: $heard -> ${persona.displayName} at ${level.label}")
        _detections.tryEmit(persona)
    }

    private companion object {
        const val SAMPLE_RATE = 16000f
        const val GRAMMAR = """["lily", "leeroy", "leroy", "[unk]"]"""
    }
}
