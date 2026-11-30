package dev.badgeassistant.android

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice as TtsVoice
import dev.badgeassistant.core.Persona
import dev.badgeassistant.core.Voice
import dev.badgeassistant.core.VoiceGender
import kotlinx.coroutines.CompletableDeferred
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Android TextToSpeech; one voice per persona gender. [speak] returns when the sentence finishes. */
class AndroidVoice(context: Context) : Voice {
    private val ready = CompletableDeferred<Boolean>()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val chosen = HashMap<VoiceGender, TtsVoice?>()

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready.complete(status == TextToSpeech.SUCCESS)
    }.apply {
        setAudioAttributes(
            AudioAttributes.Builder()
                // USAGE_MEDIA, not USAGE_ASSISTANT: media is what the badge speaker played in tests
                // (docs/zrun-protocol.md section 13.2), and it uses the normal media volume.
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {}
            override fun onDone(utteranceId: String) { pending.remove(utteranceId)?.complete(Unit) }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) { pending.remove(utteranceId)?.complete(Unit) }
            override fun onError(utteranceId: String, errorCode: Int) {
                L.w("tts error $errorCode")
                pending.remove(utteranceId)?.complete(Unit)
            }
            override fun onStop(utteranceId: String, interrupted: Boolean) { pending.remove(utteranceId)?.complete(Unit) }
        })
    }

    override suspend fun speak(persona: Persona, sentence: String) {
        if (!ready.await()) {
            L.w("tts not available")
            return
        }
        useVoiceFor(persona.gender)
        val id = UUID.randomUUID().toString()
        val done = CompletableDeferred<Unit>()
        pending[id] = done
        if (tts.speak(sentence, TextToSpeech.QUEUE_ADD, null, id) != TextToSpeech.SUCCESS) {
            pending.remove(id)
            L.w("tts speak failed")
            return
        }
        try {
            done.await()
        } catch (e: kotlinx.coroutines.CancellationException) {
            stop()
            throw e
        }
    }

    override fun stop() {
        tts.stop()
        pending.values.forEach { it.complete(Unit) }
        pending.clear()
    }

    fun shutdown() {
        stop()
        tts.shutdown()
    }

    @Synchronized
    private fun useVoiceFor(gender: VoiceGender) {
        val voice = chosen.getOrPut(gender) {
            val voices = tts.voices.orEmpty()
            val infos = voices.map { VoiceInfo(it.name, it.locale.toLanguageTag(), it.isNetworkConnectionRequired) }
            val name = VoicePicker.pick(infos, gender)
            L.i("voice for $gender: ${name ?: "engine default"}")
            voices.firstOrNull { it.name == name }
        }
        if (voice != null) tts.voice = voice else tts.language = Locale.US
    }
}
