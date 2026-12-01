package dev.badgeassistant.brain

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.RawMessageStreamEvent
import dev.badgeassistant.core.Persona
import dev.badgeassistant.core.Role
import dev.badgeassistant.core.Turn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

const val CLAUDE_MODEL = "claude-opus-5-5"

private const val FALLBACK_BETA = "server-side-fallback-2026-07-01"

class ClaudeBrain(
    private val apiKey: () -> String?,
    private val baseUrl: String = "https://api.anthropic.com",
    private val maxRetries: Int = 2,
) : Brain, TextBrain {
    private var cached: Pair<String, AnthropicClient>? = null

    @Synchronized
    private fun client(key: String): AnthropicClient {
        cached?.let { (k, c) -> if (k == key) return c }
        val c = AnthropicOkHttpClient.builder().apiKey(key).baseUrl(baseUrl).maxRetries(maxRetries).build()
        cached = key to c
        return c
    }

    override fun reply(persona: Persona, history: List<Turn>, memory: String): Flow<String> {
        val system = PersonaPrompts.system(persona) + if (memory.isBlank()) "" else "\n\n" + memory
        return streamText(buildParams(system, history))
    }

    /** Streams the text deltas of one request. */
    private fun streamText(params: MessageCreateParams): Flow<String> = flow {
        val key = apiKey()?.takeIf { it.isNotBlank() } ?: throw BrainError(BrainError.Kind.AUTH, "no key")
        val response = mapped { client(key).messages().createStreaming(params) }
        response.use {
            val events = mapped { it.stream().iterator() }
            while (true) {
                currentCoroutineContext().ensureActive()
                val event: RawMessageStreamEvent = mapped { if (events.hasNext()) events.next() else null } ?: break
                val text = event.contentBlockDelta().flatMap { it.delta().text() }.map { it.text() }.orElse(null)
                if (text != null) emit(text)
                val stop = event.messageDelta().flatMap { it.delta().stopReason() }.map { it.asString() }.orElse(null)
                if (stop == "refusal") throw BrainError(BrainError.Kind.REFUSED, "refused")
            }
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun complete(system: String, user: String, maxTokens: Long): String {
        val sb = StringBuilder()
        streamText(buildParams(system, listOf(Turn(Role.USER, user)), maxTokens)).collect { sb.append(it) }
        return sb.toString().trim()
    }

    private fun buildParams(system: String, history: List<Turn>, maxTokens: Long = 2048L): MessageCreateParams {
        val b = MessageCreateParams.builder()
            .model(CLAUDE_MODEL)
            .maxTokens(maxTokens)
            .system(system)
            .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).build())
            .putAdditionalHeader("anthropic-beta", FALLBACK_BETA)
            .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))
        history.forEach {
            when (it.role) {
                Role.USER -> b.addUserMessage(it.text)
                Role.ASSISTANT -> b.addAssistantMessage(it.text)
            }
        }
        return b.build()
    }

    /** Runs an SDK call, translating SDK failures into [BrainError] without touching collector exceptions. */
    private inline fun <T> mapped(block: () -> T): T = try {
        block()
    } catch (e: UnauthorizedException) {
        throw BrainError(BrainError.Kind.AUTH, "unauthorized", e)
    } catch (e: RateLimitException) {
        throw BrainError(BrainError.Kind.RATE_LIMIT, "rate limited", e)
    } catch (e: AnthropicIoException) {
        throw BrainError(BrainError.Kind.NETWORK, e.message ?: "network", e)
    } catch (e: AnthropicServiceException) {
        throw BrainError(BrainError.Kind.OTHER, e.message ?: "service error", e)
    } catch (e: java.io.IOException) {
        throw BrainError(BrainError.Kind.NETWORK, e.message ?: "network", e)
    } catch (e: com.anthropic.errors.AnthropicException) {
        throw BrainError(BrainError.Kind.OTHER, e.message ?: "error", e)
    }
}
