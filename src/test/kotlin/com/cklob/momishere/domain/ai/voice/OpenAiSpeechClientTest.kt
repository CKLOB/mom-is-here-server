package com.cklob.momishere.domain.ai.voice

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OpenAiSpeechClientTest {
    private val builder = RestClient.builder().baseUrl("https://api.openai.test")
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val properties = OpenAiSpeechProperties(apiKey = "test-key", sttModel = "stt-model", ttsModel = "tts-model", voice = "coral")
    private val client = OpenAiSpeechClient(builder.build(), properties)
    private val audio = AudioFile(bytes = byteArrayOf(1, 2, 3), filename = "q.m4a", contentType = "audio/m4a")

    @Test
    fun `음성 파일을 한국어 전사 API로 보내고 텍스트를 읽는다`() {
        server
            .expect(requestTo("https://api.openai.test/v1/audio/transcriptions"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(content().contentTypeCompatibleWith(MediaType.MULTIPART_FORM_DATA))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("stt-model")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"language\"")))
            .andRespond(withSuccess("""{"text":"  냉장고에 뭐가 있지?  "}""", MediaType.APPLICATION_JSON))

        assertEquals("냉장고에 뭐가 있지?", client.transcribe(audio))
        server.verify()
    }

    @Test
    fun `전사 결과가 비어 있으면 422로 알린다`() {
        server
            .expect(requestTo("https://api.openai.test/v1/audio/transcriptions"))
            .andRespond(withSuccess("""{"text":"   "}""", MediaType.APPLICATION_JSON))

        val e = assertFailsWith<ExpectedException> { client.transcribe(audio) }

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.status)
    }

    @Test
    fun `텍스트를 기본 음성으로 합성하고 mp3 바이트를 돌려준다`() {
        server
            .expect(requestTo("https://api.openai.test/v1/audio/speech"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$.model").value("tts-model"))
            .andExpect(jsonPath("$.voice").value("coral"))
            .andExpect(jsonPath("$.input").value("밥은 먹었니?"))
            .andExpect(jsonPath("$.response_format").value("mp3"))
            .andRespond(withSuccess(byteArrayOf(9, 8, 7), MediaType.parseMediaType("audio/mpeg")))

        assertContentEquals(byteArrayOf(9, 8, 7), client.synthesize("밥은 먹었니?"))
        server.verify()
    }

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
        server.expect(requestTo("https://api.openai.test/v1/audio/speech")).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS))

        val e = assertFailsWith<ExpectedException> { client.synthesize("안녕") }

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.status)
    }

    @Test
    fun `그 밖의 API 오류는 내부 내용을 숨기고 502로 바꾼다`() {
        server
            .expect(requestTo("https://api.openai.test/v1/audio/transcriptions"))
            .andRespond(withStatus(HttpStatus.UNAUTHORIZED).body("""{"error":{"message":"Incorrect API key provided"}}"""))

        val e = assertFailsWith<ExpectedException> { client.transcribe(audio) }

        assertEquals(HttpStatus.BAD_GATEWAY, e.status)
        assertEquals(false, e.message.contains("API key"))
    }

    @Test
    fun `API 키가 없으면 호출하지 않고 503으로 응답한다`() {
        val noKey = OpenAiSpeechClient(builder.build(), properties.copy(apiKey = ""))

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertFailsWith<ExpectedException> { noKey.transcribe(audio) }.status)
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertFailsWith<ExpectedException> { noKey.synthesize("안녕") }.status)
        assertEquals(
            HttpStatus.SERVICE_UNAVAILABLE,
            assertFailsWith<ExpectedException> { noKey.createRealtimeClientSecret(emptyMap()) }.status,
        )
        server.verify()
    }
}
