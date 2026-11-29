package dev.badgeassistant.android

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import dev.badgeassistant.core.Ears
import dev.badgeassistant.core.Heard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Android speech recognition on the phone mic. [listen]'s timeout covers waiting for the owner
 * to start talking; once speech begins, the recognizer decides when the utterance ends.
 */
class AndroidEars(private val context: Context) : Ears {

    override suspend fun listen(timeoutMs: Long): Heard = withContext(Dispatchers.Main) {
        val recognizer = if (SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        val timers = MainScope()
        try {
            suspendCancellableCoroutine { cont ->
                fun finish(h: Heard) { if (cont.isActive) cont.resume(h) }
                var waitForSpeech: Job? = null
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() { waitForSpeech?.cancel() }
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                    override fun onError(error: Int) {
                        finish(
                            when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Heard.Nothing
                                else -> Heard.Failed(errorName(error))
                            }
                        )
                    }
                    override fun onResults(results: Bundle?) {
                        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        L.i("heard: ${text ?: "<nothing>"}")
                        finish(if (text.isNullOrBlank()) Heard.Nothing else Heard.Text(text))
                    }
                })
                waitForSpeech = timers.launch {
                    delay(timeoutMs)
                    recognizer.cancel()
                    finish(Heard.Nothing)
                }
                timers.launch {
                    delay(timeoutMs + MAX_UTTERANCE_MS)
                    recognizer.cancel()
                    finish(Heard.Nothing)
                }
                recognizer.startListening(
                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
                        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                )
                cont.invokeOnCancellation { recognizer.cancel() }
            }
        } finally {
            timers.coroutineContext[Job]?.cancel()
            recognizer.destroy()
        }
    }

    private fun errorName(error: Int) = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "audio"
        SpeechRecognizer.ERROR_CLIENT -> "client"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "permission"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "busy"
        SpeechRecognizer.ERROR_SERVER -> "server"
        else -> "error $error"
    }

    private companion object {
        const val MAX_UTTERANCE_MS = 30_000L
    }
}
