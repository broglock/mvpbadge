package dev.badgeassistant.brain

import com.fasterxml.jackson.databind.ObjectMapper
import dev.badgeassistant.core.Persona
import dev.badgeassistant.core.Role
import dev.badgeassistant.core.Turn
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ClaudeBrainTest {
    private lateinit var server: MockWebServer
    private val history = listOf(Turn(Role.USER, "hi"))

    @Before fun setUp() { server = MockWebServer().apply { start() } }
    @After fun tearDown() { server.shutdown() }

    private fun brain(key: String? = "sk-test") =
        ClaudeBrain(apiKey = { key }, baseUrl = server.url("/").toString().trimEnd('/'), maxRetries = 0)

    private fun event(type: String, json: String) = "event: $type\ndata: $json\n\n"

    private val messageStart = event("message_start",
        """{"type":"message_start","message":{"id":"msg_1","type":"message","role":"assistant","model":"claude-opus-5-5","content":[],"stop_reason":null,"stop_sequence":null,"usage":{"input_tokens":5,"output_tokens":1}}}""")

    private fun textBlock(index: Int, vararg parts: String) = buildString {
        append(event("content_block_start", """{"type":"content_block_start","index":$index,"content_block":{"type":"text","text":""}}"""))
        parts.forEach {
            append(event("content_block_delta", """{"type":"content_block_delta","index":$index,"delta":{"type":"text_delta","text":"$it"}}"""))
        }
        append(event("content_block_stop", """{"type":"content_block_stop","index":$index}"""))
    }

    private fun thinkingBlock(index: Int) = buildString {
        append(event("content_block_start", """{"type":"content_block_start","index":$index,"content_block":{"type":"thinking","thinking":"","signature":""}}"""))
        append(event("content_block_delta", """{"type":"content_block_delta","index":$index,"delta":{"type":"thinking_delta","thinking":"hmm"}}"""))
        append(event("content_block_delta", """{"type":"content_block_delta","index":$index,"delta":{"type":"signature_delta","signature":"sig"}}"""))
        append(event("content_block_stop", """{"type":"content_block_stop","index":$index}"""))
    }

    private fun end(stopReason: String = "end_turn") =
        event("message_delta", """{"type":"message_delta","delta":{"stop_reason":"$stopReason","stop_sequence":null},"usage":{"output_tokens":5}}""") +
            event("message_stop", """{"type":"message_stop"}""")

    private fun sse(body: String) = MockResponse().setResponseCode(200)
        .setHeader("Content-Type", "text/event-stream").setBody(body)

    private fun errorResponse(code: Int, type: String) = MockResponse().setResponseCode(code)
        .setHeader("Content-Type", "application/json")
        .setBody("""{"type":"error","error":{"type":"$type","message":"nope"}}""")

    private fun expectKind(kind: BrainError.Kind, block: suspend () -> Unit) = runBlocking {
        try { block(); fail("expected BrainError $kind") } catch (e: BrainError) { assertEquals(kind, e.kind) }
    }

    @Test fun streamsTextDeltasInOrder() = runBlocking {
        server.enqueue(sse(messageStart + textBlock(0, "Hi", " there.") + end()))
        assertEquals(listOf("Hi", " there."), brain().reply(Persona.LILI, history).toList())
    }

    @Test fun ignoresThinkingBlocks() = runBlocking {
        server.enqueue(sse(messageStart + thinkingBlock(0) + textBlock(1, "Yo.") + end()))
        assertEquals(listOf("Yo."), brain().reply(Persona.LILI, history).toList())
    }

    @Test fun sendsModelEffortSystemAndHistory() = runBlocking {
        server.enqueue(sse(messageStart + textBlock(0, "ok") + end()))
        val h = listOf(Turn(Role.USER, "hi"), Turn(Role.ASSISTANT, "hello"), Turn(Role.USER, "again"))
        brain().reply(Persona.LILI, h).toList()
        val req = server.takeRequest()
        val json = ObjectMapper().readTree(req.body.readUtf8())
        assertEquals("claude-opus-5-5", json["model"].asText())
        assertEquals("low", json["output_config"]["effort"].asText())
        assertEquals(2048, json["max_tokens"].asInt())
        assertTrue(json["system"].toString().contains("LiLi"))
        assertEquals(listOf("user", "assistant", "user"), json["messages"].map { it["role"].asText() })
        assertEquals("again", json["messages"][2]["content"].let { if (it.isTextual) it.asText() else it[0]["text"].asText() })
        assertEquals("default", json["fallbacks"].asText())
        assertTrue(req.getHeader("anthropic-beta")!!.contains("server-side-fallback-2026-07-01"))
        assertTrue(req.getHeader("Authorization")!!.contains("sk-test"))
    }

    @Test fun unauthorized_mapsToAuth() = expectKind(BrainError.Kind.AUTH) {
        server.enqueue(errorResponse(401, "authentication_error"))
        brain().reply(Persona.LILI, history).toList()
    }

    @Test fun rateLimited_mapsToRateLimit() = expectKind(BrainError.Kind.RATE_LIMIT) {
        server.enqueue(errorResponse(429, "rate_limit_error"))
        brain().reply(Persona.LILI, history).toList()
    }

    @Test fun serverError_mapsToBrainErrorKind() = expectKind(BrainError.Kind.OTHER) {
        server.enqueue(errorResponse(500, "api_error"))
        brain().reply(Persona.LILI, history).toList()
    }

    @Test fun refusalStopReason_mapsToRefused() = runBlocking {
        server.enqueue(sse(messageStart + textBlock(0, "Well.") + end("refusal")))
        val got = mutableListOf<String>()
        try {
            brain().reply(Persona.LILI, history).collect { got += it }
            fail("expected REFUSED")
        } catch (e: BrainError) {
            assertEquals(BrainError.Kind.REFUSED, e.kind)
        }
        assertEquals(listOf("Well."), got)
    }

    @Test fun missingKey_failsWithoutNetwork() {
        expectKind(BrainError.Kind.AUTH) { brain(key = null).reply(Persona.LILI, history).toList() }
        assertEquals(0, server.requestCount)
    }
}
