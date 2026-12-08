package com.cklob.momishere.domain.ai.chat

import com.cklob.momishere.global.exception.ExpectedException
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AnthropicClientTest {
    private val builder = RestClient.builder().baseUrl("https://api.anthropic.test")
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val properties = AnthropicProperties(apiKey = "test-key", model = "claude-sonnet-5-5")
    private val client = AnthropicClient(builder.build(), properties, jacksonObjectMapper())

    @Test
    fun `메시지 API를 호출하고 답변을 읽는다`() {
        server
            .expect(requestTo("https://api.anthropic.test/v1/messages"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$.model").value("claude-sonnet-5-5"))
            .andExpect(jsonPath("$.messages[0].content").value("질문"))
            .andRespond(
                withSuccess(
                    """{"stop_reason":"end_turn","content":[{"type":"text","text":"{\"answer\":\"네\",\"usedSourceIds\":[],\"suggestedTasks\":[]}"}]}""",
                    MediaType.APPLICATION_JSON,
                ),
            )

        val answer = client.ask("시스템", listOf(LlmMessage("user", "질문")))

        assertEquals("네", answer.answer)
        server.verify()
    }

    @Test
    fun `요청 한도 초과나 과부하는 503과 안전한 메시지로 바꾼다`() {
        server.expect(requestTo("https://api.anthropic.test/v1/messages")).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS))

        val e = assertFailsWith<ExpectedException> { client.ask("시스템", listOf(LlmMessage("user", "질문"))) }

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.status)
    }

    @Test
    fun `그 밖의 API 오류는 내부 내용을 숨기고 502로 바꾼다`() {
        server
            .expect(requestTo("https://api.anthropic.test/v1/messages"))
            .andRespond(withStatus(HttpStatus.UNAUTHORIZED).body("""{"error":{"message":"invalid x-api-key"}}"""))

        val e = assertFailsWith<ExpectedException> { client.ask("시스템", listOf(LlmMessage("user", "질문"))) }

        assertEquals(HttpStatus.BAD_GATEWAY, e.status)
        assertEquals(false, e.message.contains("x-api-key"))
    }

    @Test
    fun `API 키가 없으면 호출하지 않고 503으로 응답한다`() {
        val noKey = AnthropicClient(builder.build(), properties.copy(apiKey = ""), jacksonObjectMapper())

        val e = assertFailsWith<ExpectedException> { noKey.ask("시스템", listOf(LlmMessage("user", "질문"))) }

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.status)
        server.verify()
    }
}
