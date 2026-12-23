package com.cklob.momishere.global.ai

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.briefing.BriefingPriority
import com.cklob.momishere.domain.briefing.toBriefingPriority
import com.cklob.momishere.global.ai.client.apis.NagsApi
import com.cklob.momishere.global.ai.client.models.BriefingItem
import com.cklob.momishere.global.ai.client.models.BriefingResponse
import com.cklob.momishere.global.ai.client.models.NagRequest
import com.cklob.momishere.global.ai.client.models.NagSituation
import com.cklob.momishere.global.exception.ExpectedException
import com.sun.net.httpserver.Headers
import com.sun.net.httpserver.HttpServer
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.time.Duration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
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
        path: String = "/v1/nags",
    ) {
        server.createContext(path) { exchange ->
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

    @Test
    fun `받은 정수 priority를 순서가 아니라 값으로 읽는다`() {
        respondBriefing(1, 2, 3)

        val items = callBriefing().items

        assertEquals(listOf(BriefingPriority.HIGH, BriefingPriority.MEDIUM, BriefingPriority.LOW), items.map { it.toBriefingPriority() })
        // 문자열 enum은 그대로 읽는다
        assertEquals(BriefingItem.Kind.CHORE, items.first().kind)
    }

    @Test
    fun `범위를 벗어난 priority 0은 다른 값이 되지 않고 실패한다`() {
        respondBriefing(1, 0)

        assertFailsWith<ExpectedException> { callBriefing() }
    }

    @Test
    fun `범위를 벗어난 priority 4는 다른 값이 되지 않고 실패한다`() {
        respondBriefing(1, 4)

        assertFailsWith<ExpectedException> { callBriefing() }
    }

    @Test
    fun `intensity는 따옴표 없는 정수로 보낸다`() {
        respond(200, """{"text":"우산 챙겨!"}""")

        val sent =
            NagRequest.Intensity.entries.flatMap { intensity ->
                val request = nagRequest.copy(intensity = intensity)
                // 생성 API로 보낼 때와, 잔소리처럼 언어를 덧붙여 보낼 때
                listOf<Any>(request, withLanguage(request, MemberLanguage.KO)).map { body ->
                    client().call(7L) {
                        it
                            .post()
                            .uri("/v1/nags")
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(body)
                            .retrieve()
                            .toBodilessEntity()
                    }
                    val json = assertNotNull(receivedBody)
                    // 문자열 enum은 그대로 보낸다
                    assertContains(json, "\"style\":\"gentle\"")
                    Regex("\"intensity\":([^,}]+)").find(json)?.groupValues?.get(1)
                }
            }

        assertEquals(listOf<String?>("1", "1", "2", "2", "3", "3"), sent)
    }

    private fun respondBriefing(vararg priorities: Int) {
        val items =
            priorities.joinToString(",") {
                """{"id":"i$it","kind":"chore","title":"t","reason":"r","priority":$it,"source":"ai"}"""
            }
        respond(200, """{"summary":"s","items":[$items]}""", path = "/v1/briefings")
    }

    private fun callBriefing(): BriefingResponse =
        client().call(7L) {
            val response =
                it
                    .post()
                    .uri("/v1/briefings")
                    .retrieve()
                    .body(BriefingResponse::class.java)
            assertNotNull(response)
        }

    private companion object {
        val nagRequest =
            NagRequest(situation = NagSituation(task = "우산 챙기기"), style = NagRequest.Style.GENTLE, intensity = NagRequest.Intensity._1)
    }
}
