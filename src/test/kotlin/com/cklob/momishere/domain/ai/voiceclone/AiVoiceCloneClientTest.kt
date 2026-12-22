package com.cklob.momishere.domain.ai.voiceclone

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxyUtil
import ch.qos.logback.core.read.ListAppender
import com.cklob.momishere.domain.ai.voice.AudioFile
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.AiServiceProperties
import com.cklob.momishere.global.exception.ExpectedException
import com.sun.net.httpserver.HttpServer
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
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

        client.deleteVoice("abc123")

        assertEquals("DELETE", method)
        assertEquals("/v1/voice/clones/abc123", path)
        assertNull(userId)
    }

    @Test
    fun `음색 삭제가 연결 실패로 끝나도 음색 ID를 로그에 남기지 않는다`() {
        val logs = ListAppender<ILoggingEvent>().apply { start() }
        val logger = LoggerFactory.getLogger(AiServiceClient::class.java) as Logger
        logger.addAppender(logs)
        server.stop(0)
        try {
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertFailsWith<ExpectedException> { client.deleteVoice("abc123") }.status)
        } finally {
            logger.detachAppender(logs)
        }

        assertEquals(1, logs.list.size)
        assertFalse(
            logs.list.any {
                it.formattedMessage.contains("abc123") ||
                    ThrowableProxyUtil.asString(it.throwableProxy).contains("abc123")
            },
        )
    }

    @Test
    fun `AI 서비스가 샘플을 422 INVALID_INPUT으로 거절하면 422로 알린다`() {
        respond(
            422,
            problem(422, "INVALID_INPUT", "음성 샘플로 음색을 만들 수 없습니다.", retryable = false),
            "application/problem+json",
        )

        val e = assertFailsWith<ExpectedException> { client.createVoice(7L, sample) }

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.status)
        assertTrue(e.message.contains("음성 샘플"))
    }

    @Test
    fun `AI 서비스가 재시도 불가 400을 주면 422로 알린다`() {
        respond(
            400,
            problem(400, "INVALID_INPUT", "잘못된 요청", retryable = false),
            "application/problem+json",
        )

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, assertFailsWith<ExpectedException> { client.createVoice(7L, sample) }.status)
    }

    @Test
    fun `AI 서비스가 401 인증 오류를 주면 502로 알린다`() {
        respond(401, problem(401, "UNAUTHORIZED", "unauthorized", retryable = false), "application/problem+json")

        assertEquals(HttpStatus.BAD_GATEWAY, assertFailsWith<ExpectedException> { client.createVoice(7L, sample) }.status)
    }

    @Test
    fun `AI 서비스가 500 오류를 주면 502로 알린다`() {
        respond(500, problem(500, "INTERNAL_ERROR", "error", retryable = false), "application/problem+json")

        assertEquals(HttpStatus.BAD_GATEWAY, assertFailsWith<ExpectedException> { client.createVoice(7L, sample) }.status)
    }

    @Test
    fun `AI 서비스가 504 타임아웃을 주면 504로 알린다`() {
        respond(504, problem(504, "UPSTREAM_TIMEOUT", "timeout", retryable = true), "application/problem+json")

        assertEquals(HttpStatus.GATEWAY_TIMEOUT, assertFailsWith<ExpectedException> { client.createVoice(7L, sample) }.status)
    }

    @Test
    fun `AI 서비스가 재시도 가능한 오류를 주면 503으로 알린다`() {
        respond(503, """{"code":"UPSTREAM_UNAVAILABLE","retryable":true}""", "application/problem+json")

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertFailsWith<ExpectedException> { client.deleteVoice("abc123") }.status)
    }

    private fun problem(
        status: Int,
        code: String,
        detail: String,
        retryable: Boolean,
    ) = """{"type":"about:blank","title":"t","status":$status,"detail":"$detail","code":"$code","retryable":$retryable,"requestId":null}"""
}
