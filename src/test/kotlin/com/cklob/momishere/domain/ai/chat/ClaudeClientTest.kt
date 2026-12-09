package com.cklob.momishere.domain.ai.chat

import com.anthropic.core.JsonValue
import com.anthropic.core.http.Headers
import com.anthropic.core.jsonMapper
import com.anthropic.errors.AnthropicInvalidDataException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.InternalServerException
import com.anthropic.errors.OverloadedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.messages.BetaMessage
import com.cklob.momishere.global.exception.ExpectedException
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.springframework.http.HttpStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class ClaudeClientTest {
    private val headers = Headers.builder().build()
    private val body = JsonValue.from(mapOf("error" to mapOf("message" to "invalid x-api-key")))

    @Test
    fun `요청 한도 초과와 과부하와 연결 실패는 503으로 바꾼다`() {
        val errors =
            listOf(
                RateLimitException
                    .builder()
                    .headers(headers)
                    .body(body)
                    .build(),
                OverloadedException
                    .builder()
                    .headers(headers)
                    .body(body)
                    .build(),
                AnthropicIoException("connection reset"),
            )

        errors.forEach { assertEquals(HttpStatus.SERVICE_UNAVAILABLE, toExpectedException(it).status) }
    }

    @Test
    fun `그 밖의 API 오류는 내부 내용을 숨기고 502로 바꾼다`() {
        val errors =
            listOf(
                UnauthorizedException
                    .builder()
                    .headers(headers)
                    .body(body)
                    .build(),
                InternalServerException
                    .builder()
                    .statusCode(500)
                    .headers(headers)
                    .body(body)
                    .build(),
                AnthropicInvalidDataException("bad json"),
            )

        errors.forEach {
            val e = toExpectedException(it)
            assertEquals(HttpStatus.BAD_GATEWAY, e.status)
            assertFalse(e.message.contains("x-api-key"))
        }
    }

    @Test
    fun `SDK 응답에서 생각 블록과 대체 블록을 건너뛰고 텍스트 블록의 답변을 읽는다`() {
        val json =
            """
            {"id":"msg_1","type":"message","role":"assistant","model":"claude-opus-5-5",
             "content":[{"type":"thinking","thinking":"","signature":"sig"},
                        {"type":"text","text":"{\"answer\":\"네\",\"usedSourceIds\":[3],\"suggestedTasks\":[]}"}],
             "stop_reason":"end_turn","stop_sequence":null,
             "usage":{"input_tokens":10,"output_tokens":5}}
            """.trimIndent()
        val message = jsonMapper().readValue(json, BetaMessage::class.java)

        assertEquals(LlmAnswer("네", listOf(3L), emptyList()), parseMessage(message, jacksonObjectMapper()))
    }

    @Test
    fun `API 키가 없으면 호출하지 않고 503으로 응답한다`() {
        val client = ClaudeClient(AnthropicProperties(apiKey = ""), jacksonObjectMapper())

        val e = assertFailsWith<ExpectedException> { client.ask("시스템", listOf(LlmMessage("user", "질문"))) }

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.status)
    }
}
