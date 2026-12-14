package com.cklob.momishere.global.ai

import com.cklob.momishere.global.ai.client.apis.NagsApi
import com.cklob.momishere.global.ai.client.models.NagRequest
import com.cklob.momishere.global.ai.client.models.NagSituation
import com.cklob.momishere.global.exception.ExpectedException
import com.sun.net.httpserver.Headers
import com.sun.net.httpserver.HttpServer
import org.springframework.http.HttpStatus
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.time.Duration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class AiServiceClientTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { start() }
    private val baseUrl = "http://127.0.0.1:${server.address.port}"
    private var received: Headers? = null
    private var receivedBody: String? = null

    @AfterTest
    fun stop() = server.stop(0)

    private fun respond(
        status: Int,
        body: String,
        contentType: String = "application/json",
        delay: Duration = Duration.ZERO,
    ) {
        server.createContext("/v1/nags") { exchange ->
            received = exchange.requestHeaders
            receivedBody = exchange.requestBody.readAllBytes().decodeToString()
            Thread.sleep(delay.toMillis())
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", contentType)
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
    }

    private fun client(properties: AiServiceProperties = AiServiceProperties(baseUrl = baseUrl, serviceToken = "svc-token")) =
        AiServiceClient(RestClient.builder(), properties)

    private fun callNag(client: AiServiceClient = client()) = client.call(7L) { NagsApi(it).createNagV1NagsPost(nagRequest) }

    private fun problem(
        status: Int,
        code: String,
        retryable: Boolean,
    ) = """{"type":"about:blank","title":"t","status":$status,"detail":"d","code":"$code","retryable":$retryable,"requestId":null}"""

    @Test
    fun `서비스 토큰과 사용자·요청 ID 헤더를 보내고 응답을 생성 모델로 읽는다`() {
        respond(200, """{"text":"우산 챙겨!"}""")

        val response = callNag()

        assertEquals("우산 챙겨!", response.text)
        val headers = assertNotNull(received)
        assertEquals("Bearer svc-token", headers.getFirst("Authorization"))
        assertEquals("7", headers.getFirst("X-User-Id"))
        assertNotNull(headers.getFirst("X-Request-Id"))
        // null 필드(situation.context)는 보내지 않는다
        assertEquals(false, assertNotNull(receivedBody).contains("null"))
    }

    @Test
    fun `주소나 서비스 토큰이 비어 있으면 호출하지 않고 503이다`() {
        val e = assertFailsWith<ExpectedException> { callNag(client(AiServiceProperties(baseUrl = baseUrl, serviceToken = ""))) }

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.status)
        assertEquals(null, received)
    }

    @Test
    fun `retryable 오류는 503이다`() {
        respond(503, problem(503, "UPSTREAM_UNAVAILABLE", true), "application/problem+json")

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertFailsWith<ExpectedException> { callNag() }.status)
    }

    @Test
    fun `제공자 타임아웃은 504다`() {
        respond(504, problem(504, "UPSTREAM_TIMEOUT", true), "application/problem+json")

        assertEquals(HttpStatus.GATEWAY_TIMEOUT, assertFailsWith<ExpectedException> { callNag() }.status)
    }

    @Test
    fun `차단된 내용은 422다`() {
        respond(422, problem(422, "CONTENT_BLOCKED", false), "application/problem+json")

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, assertFailsWith<ExpectedException> { callNag() }.status)
    }

    @Test
    fun `재시도할 수 없는 그 밖의 오류는 502다`() {
        respond(401, problem(401, "UNAUTHORIZED", false), "application/problem+json")

        assertEquals(HttpStatus.BAD_GATEWAY, assertFailsWith<ExpectedException> { callNag() }.status)
    }

    @Test
    fun `Problem Details가 아닌 503 응답은 503이다`() {
        respond(503, "<html>bad gateway</html>", "text/html")

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertFailsWith<ExpectedException> { callNag() }.status)
    }

    @Test
    fun `응답 대기 시간을 넘기면 504다`() {
        respond(200, """{"text":"늦음"}""", delay = Duration.ofMillis(500))
        val properties = AiServiceProperties(baseUrl = baseUrl, serviceToken = "svc-token", readTimeout = Duration.ofMillis(100))

        assertEquals(HttpStatus.GATEWAY_TIMEOUT, assertFailsWith<ExpectedException> { callNag(client(properties)) }.status)
    }

    @Test
    fun `AI 서비스에 연결할 수 없으면 503이다`() {
        server.stop(0)

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertFailsWith<ExpectedException> { callNag() }.status)
    }

    private companion object {
        val nagRequest =
            NagRequest(situation = NagSituation(task = "우산 챙기기"), style = NagRequest.Style.GENTLE, intensity = NagRequest.Intensity._1)
    }
}
