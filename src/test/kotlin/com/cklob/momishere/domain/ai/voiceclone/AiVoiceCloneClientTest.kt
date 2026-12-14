package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.domain.ai.voice.AudioFile
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.AiServiceProperties
import com.cklob.momishere.global.exception.ExpectedException
import com.sun.net.httpserver.HttpServer
import org.springframework.http.HttpStatus
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AiVoiceCloneClientTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { start() }
    private val client =
        AiVoiceCloneClient(
            AiServiceClient(
                RestClient.builder(),
                AiServiceProperties(baseUrl = "http://127.0.0.1:${server.address.port}", serviceToken = "svc-token"),
            ),
        )
    private var method: String? = null
    private var path: String? = null
    private var userId: String? = null
    private var requestBody: String? = null
    private val sample = AudioFile(bytes = byteArrayOf(1, 2, 3), filename = "s.m4a", contentType = "audio/m4a")

    @AfterTest
    fun stop() = server.stop(0)

    private fun respond(
        status: Int,
        body: String = "",
        contentType: String = "application/json",
    ) = server.createContext("/") { exchange ->
        method = exchange.requestMethod
        path = exchange.requestURI.path
        userId = exchange.requestHeaders.getFirst("X-User-Id")
        requestBody = exchange.requestBody.readAllBytes().decodeToString()
        exchange.responseHeaders.add("Content-Type", contentType)
        val bytes = body.toByteArray()
        exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    @Test
    fun `음성 샘플을 AI 서비스 클론 API로 보내고 voiceId를 읽는다`() {
        respond(201, """{"voiceId":"abc123"}""")

        assertEquals("abc123", client.createVoice(7L, sample))
        assertEquals("POST", method)
        assertEquals("/v1/voice/clones", path)
        assertEquals("7", userId)
        assertTrue(requestBody!!.contains("name=\"audio\""))
    }

    @Test
    fun `voiceId가 비어 있으면 502로 알린다`() {
        respond(201, """{"voiceId":""}""")

        assertEquals(HttpStatus.BAD_GATEWAY, assertFailsWith<ExpectedException> { client.createVoice(7L, sample) }.status)
    }

    @Test
    fun `음색 삭제는 voiceId 경로로 DELETE를 보낸다`() {
        respond(204)

        client.deleteVoice(7L, "abc123")

        assertEquals("DELETE", method)
        assertEquals("/v1/voice/clones/abc123", path)
        assertEquals("7", userId)
    }

    @Test
    fun `AI 서비스가 재시도 가능한 오류를 주면 503으로 알린다`() {
        respond(503, """{"code":"UPSTREAM_UNAVAILABLE","retryable":true}""", "application/problem+json")

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertFailsWith<ExpectedException> { client.deleteVoice(7L, "abc123") }.status)
    }
}
