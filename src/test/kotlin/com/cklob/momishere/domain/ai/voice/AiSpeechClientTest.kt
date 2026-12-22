package com.cklob.momishere.domain.ai.voice

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.AiServiceProperties
import com.cklob.momishere.global.exception.ExpectedException
import com.sun.net.httpserver.HttpServer
import org.springframework.http.HttpStatus
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AiSpeechClientTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { start() }
    private val client =
        AiSpeechClient(
            AiServiceClient(
                RestClient.builder(),
                AiServiceProperties(baseUrl = "http://127.0.0.1:${server.address.port}", serviceToken = "svc-token"),
            ),
        )
    private var path: String? = null
    private var userId: String? = null
    private var requestBody: String? = null
    private val audio = AudioFile(bytes = byteArrayOf(1, 2, 3), filename = "q.m4a", contentType = "audio/m4a")

    @AfterTest
    fun stop() = server.stop(0)

    private fun respond(
        status: Int,
        body: ByteArray,
        contentType: String,
    ) = server.createContext("/") { exchange ->
        path = exchange.requestURI.path
        userId = exchange.requestHeaders.getFirst("X-User-Id")
        requestBody = exchange.requestBody.readAllBytes().decodeToString()
        exchange.responseHeaders.add("Content-Type", contentType)
        exchange.sendResponseHeaders(status, body.size.toLong())
        exchange.responseBody.use { it.write(body) }
    }

    @Test
    fun `음성 파일을 AI 서비스 전사 API로 보내고 텍스트를 읽는다`() {
        respond(200, """{"text":"  냉장고에 뭐가 있지?  "}""".toByteArray(), "application/json")

        assertEquals("냉장고에 뭐가 있지?", client.transcribe(7L, audio))
        assertEquals("/v1/voice/transcriptions", path)
        assertEquals("7", userId)
        assertTrue(requestBody!!.contains("name=\"audio\""))
        assertTrue(requestBody!!.contains("name=\"language\""))
        assertTrue(requestBody!!.contains("ko"))
    }

    @Test
    fun `음성 전사 시 지정한 언어를 form field로 보낸다`() {
        respond(200, """{"text":"Hello"}""".toByteArray(), "application/json")

        assertEquals("Hello", client.transcribe(7L, audio, MemberLanguage.EN))
        assertTrue(requestBody!!.contains("name=\"language\""))
        assertTrue(requestBody!!.contains("en"))
    }

    @Test
    fun `전사 결과가 비어 있으면 422로 알린다`() {
        respond(200, """{"text":"   "}""".toByteArray(), "application/json")

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, assertFailsWith<ExpectedException> { client.transcribe(7L, audio) }.status)
    }

    @Test
    fun `기본 음성은 voiceId 없이 합성한다`() {
        respond(200, byteArrayOf(9, 8, 7), "audio/mpeg")

        assertContentEquals(byteArrayOf(9, 8, 7), client.synthesize(7L, "밥은 먹었니?"))
        assertEquals("/v1/voice/speech", path)
        assertEquals("""{"text":"밥은 먹었니?","language":"ko"}""", requestBody)
    }

    @Test
    fun `등록한 음색은 providerVoiceId를 voiceId로 보낸다`() {
        respond(200, byteArrayOf(1), "audio/mpeg")

        client.synthesize(7L, "안녕", "v123", MemberLanguage.JA)

        assertEquals("""{"text":"안녕","voiceId":"v123","language":"ja"}""", requestBody)
    }

    @Test
    fun `AI 서비스의 CONTENT_BLOCKED는 422로 옮긴다`() {
        respond(
            422,
            """{"type":"about:blank","title":"t","status":422,"detail":"d","code":"CONTENT_BLOCKED","retryable":false,"requestId":null}"""
                .toByteArray(),
            "application/problem+json",
        )

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, assertFailsWith<ExpectedException> { client.synthesize(7L, "안녕") }.status)
    }
}
