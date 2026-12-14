package com.cklob.momishere.domain.ai.voice

import com.cklob.momishere.global.exception.ExpectedException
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

class OpenAiSpeechClientTest {
    private val builder = RestClient.builder().baseUrl("https://api.openai.test")
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val properties = OpenAiSpeechProperties(apiKey = "test-key")
    private val client = OpenAiSpeechClient(builder.build(), properties)

    @Test
    fun `실시간 통화용 임시 키를 만들고 키와 만료 시각을 읽는다`() {
        server
            .expect(requestTo("https://api.openai.test/v1/realtime/client_secrets"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$.session.type").value("realtime"))
            .andRespond(withSuccess("""{"value":"ek_123","expires_at":1765274400,"session":{}}""", MediaType.APPLICATION_JSON))

        val secret = client.createRealtimeClientSecret(mapOf("session" to mapOf("type" to "realtime")))

        assertEquals("ek_123", secret.value)
        assertEquals(java.time.Instant.ofEpochSecond(1765274400), secret.expiresAt)
        server.verify()
    }

    @Test
    fun `요청 한도 초과나 일시 장애는 503으로 바꾼다`() {
        server.expect(requestTo("https://api.openai.test/v1/realtime/client_secrets")).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS))

        val e = assertFailsWith<ExpectedException> { client.createRealtimeClientSecret(emptyMap()) }

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.status)
    }

    @Test
    fun `그 밖의 API 오류는 내부 내용을 숨기고 502로 바꾼다`() {
        server
            .expect(requestTo("https://api.openai.test/v1/realtime/client_secrets"))
            .andRespond(withStatus(HttpStatus.UNAUTHORIZED).body("""{"error":{"message":"Incorrect API key provided"}}"""))

        val e = assertFailsWith<ExpectedException> { client.createRealtimeClientSecret(emptyMap()) }

        assertEquals(HttpStatus.BAD_GATEWAY, e.status)
        assertEquals(false, e.message.contains("API key"))
    }

    @Test
    fun `API 키가 없으면 호출하지 않고 503으로 응답한다`() {
        val noKey = OpenAiSpeechClient(builder.build(), properties.copy(apiKey = ""))

        assertEquals(
            HttpStatus.SERVICE_UNAVAILABLE,
            assertFailsWith<ExpectedException> { noKey.createRealtimeClientSecret(emptyMap()) }.status,
        )
        server.verify()
    }
}
