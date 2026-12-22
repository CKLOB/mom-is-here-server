package com.cklob.momishere.domain.notification

import com.fasterxml.jackson.databind.ObjectMapper
import io.jsonwebtoken.Jwts
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentMatchers.any
import org.mockito.BDDMockito.given
import org.mockito.BDDMockito.willAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.ByteBuffer
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.Flow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ApnsVoipPushSenderTest {
    private val keyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val deviceTokenCleaner = mock(DeviceTokenCleaner::class.java)
    private val httpClient = mock(HttpClient::class.java)
    private val objectMapper = ObjectMapper()
    private val fixedNow = Instant.parse("2026-12-21T03:00:00Z")

    private fun sender(production: Boolean = false) =
        ApnsVoipPushSender(
            keyId = "KEY1234567",
            teamId = "TEAM123456",
            privateKey = keyPair.private,
            topic = "com.cklob.momishere.voip",
            production = production,
            deviceTokenCleaner = deviceTokenCleaner,
            objectMapper = objectMapper,
            httpClient = httpClient,
            clock = Clock.fixed(fixedNow, ZoneOffset.UTC),
        )

    @Test
    fun `ES256 JWT를 생성해 APNs VoIP HTTP2 요청 헤더와 주소를 구성한다`() {
        val voipSender = sender(production = false)
        val request =
            voipSender.buildRequest(
                token = "deadbeef",
                payload = mapOf("type" to "CHECK_IN_CALL", "checkInCallId" to "7", "callerName" to "엄마"),
                expirationEpochSeconds = fixedNow.epochSecond + 60,
            )

        assertEquals("https://api.sandbox.push.apple.com/3/device/deadbeef", request.uri().toString())
        assertEquals("com.cklob.momishere.voip", request.headers().firstValue("apns-topic").orElse(null))
        assertEquals("voip", request.headers().firstValue("apns-push-type").orElse(null))
        assertEquals("10", request.headers().firstValue("apns-priority").orElse(null))
        assertEquals((fixedNow.epochSecond + 60).toString(), request.headers().firstValue("apns-expiration").orElse(null))

        val authHeader = request.headers().firstValue("authorization").orElseThrow()
        assertTrue(authHeader.startsWith("bearer "))
        val jwt = authHeader.removePrefix("bearer ")
        val parsed =
            Jwts
                .parser()
                .verifyWith(keyPair.public)
                .build()
                .parseSignedClaims(jwt)
        assertEquals("KEY1234567", parsed.header.keyId)
        assertEquals("TEAM123456", parsed.payload.issuer)
        assertEquals(
            fixedNow.epochSecond,
            parsed.payload.issuedAt
                .toInstant()
                .epochSecond,
        )
    }

    @Test
    fun `운영 모드에서는 api push apple com 호스트를 사용하고 provider 토큰을 45분간 재사용한다`() {
        val voipSender = sender(production = true)

        val request = voipSender.buildRequest("tok1", mapOf("type" to "CHECK_IN_CALL"), 0)
        assertEquals("https://api.push.apple.com/3/device/tok1", request.uri().toString())

        val firstToken = voipSender.providerToken(fixedNow)
        val cachedToken = voipSender.providerToken(fixedNow.plusSeconds(44 * 60))
        val refreshedToken = voipSender.providerToken(fixedNow.plusSeconds(46 * 60))

        assertEquals(firstToken, cachedToken)
        assertNotEquals(firstToken, refreshedToken)
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `APNs 410 응답이면 만료된 VoIP 토큰을 삭제한다`() {
        val response = mock(HttpResponse::class.java) as HttpResponse<String>
        given(response.statusCode()).willReturn(410)
        given(response.body()).willReturn("""{"reason":"Unregistered"}""")
        given(httpClient.send(any(HttpRequest::class.java), any<HttpResponse.BodyHandler<String>>())).willReturn(response)

        sender().sendVoip("expired-voip-token", mapOf("type" to "CHECK_IN_CALL"), 0)

        verify(deviceTokenCleaner).deleteByToken("expired-voip-token")
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `APNs 400 BadDeviceToken 응답이면 무효한 VoIP 토큰을 삭제한다`() {
        val response = mock(HttpResponse::class.java) as HttpResponse<String>
        given(response.statusCode()).willReturn(400)
        given(response.body()).willReturn("""{"reason":"BadDeviceToken"}""")
        given(httpClient.send(any(HttpRequest::class.java), any<HttpResponse.BodyHandler<String>>())).willReturn(response)

        sender().sendVoip("bad-voip-token", mapOf("type" to "CHECK_IN_CALL"), 0)

        verify(deviceTokenCleaner).deleteByToken("bad-voip-token")
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `APNs 500 오류는 예외를 전파하지 않고 토큰을 유지한다`() {
        val response = mock(HttpResponse::class.java) as HttpResponse<String>
        given(response.statusCode()).willReturn(500)
        given(response.body()).willReturn("""{"reason":"InternalServerError"}""")
        given(httpClient.send(any(HttpRequest::class.java), any<HttpResponse.BodyHandler<String>>())).willReturn(response)

        sender().sendVoip("valid-voip-token", mapOf("type" to "CHECK_IN_CALL"), 0)

        verifyNoInteractions(deviceTokenCleaner)
    }

    @Test
    fun `iOS 일반 alert 푸시 요청 헤더와 본문을 APNs 규격에 맞게 구성한다`() {
        val alertSender = sender(production = false)
        val request =
            alertSender.buildAlertRequest(
                token = "ios-apns-token",
                title = "엄빠",
                body = "설거지 했니?",
                data = mapOf("deepLink" to "/routines", "notificationId" to "42", "aps" to "ignored"),
            )

        assertEquals("https://api.sandbox.push.apple.com/3/device/ios-apns-token", request.uri().toString())
        assertEquals("com.cklob.momishere", request.headers().firstValue("apns-topic").orElse(null))
        assertEquals("alert", request.headers().firstValue("apns-push-type").orElse(null))
        assertEquals("10", request.headers().firstValue("apns-priority").orElse(null))
        assertFalse(request.headers().firstValue("apns-expiration").isPresent)

        val authHeader = request.headers().firstValue("authorization").orElseThrow()
        assertTrue(authHeader.startsWith("bearer "))
        val parsed =
            Jwts
                .parser()
                .verifyWith(keyPair.public)
                .build()
                .parseSignedClaims(authHeader.removePrefix("bearer "))
        assertEquals("KEY1234567", parsed.header.keyId)
        assertEquals("TEAM123456", parsed.payload.issuer)

        val json = objectMapper.readTree(request.bodyAsString())
        assertEquals("엄빠", json["aps"]["alert"]["title"].asText())
        assertEquals("설거지 했니?", json["aps"]["alert"]["body"].asText())
        assertEquals("default", json["aps"]["sound"].asText())
        assertEquals("/routines", json["deepLink"].asText())
        assertEquals("42", json["notificationId"].asText())
    }

    @Test
    fun `deepLink가 없으면 APNs 본문에도 deepLink 키가 없다`() {
        val request = sender().buildAlertRequest("tok", "엄빠", "안녕", mapOf("notificationId" to "42"))

        val json = objectMapper.readTree(request.bodyAsString())
        assertEquals(setOf("aps", "notificationId"), json.fieldNames().asSequence().toSet())
    }

    @Test
    fun `iOS 일반 alert 푸시도 운영 모드에서 api push apple com 호스트를 사용한다`() {
        val request = sender(production = true).buildAlertRequest("tok-prod", "엄빠", "안녕")

        assertEquals("https://api.push.apple.com/3/device/tok-prod", request.uri().toString())
        assertEquals("com.cklob.momishere", request.headers().firstValue("apns-topic").orElse(null))
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `alert 푸시에서 APNs 410 응답이면 만료된 iOS 토큰을 삭제한다`() {
        val response = mock(HttpResponse::class.java) as HttpResponse<String>
        given(response.statusCode()).willReturn(410)
        given(response.body()).willReturn("""{"reason":"Unregistered"}""")
        given(httpClient.send(any(HttpRequest::class.java), any<HttpResponse.BodyHandler<String>>())).willReturn(response)

        sender().sendAlert("expired-ios-token", "엄빠", "안녕")

        verify(deviceTokenCleaner).deleteByToken("expired-ios-token")
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `alert 푸시에서 APNs 400 BadDeviceToken 응답이면 무효한 iOS 토큰을 삭제한다`() {
        val response = mock(HttpResponse::class.java) as HttpResponse<String>
        given(response.statusCode()).willReturn(400)
        given(response.body()).willReturn("""{"reason":"BadDeviceToken"}""")
        given(httpClient.send(any(HttpRequest::class.java), any<HttpResponse.BodyHandler<String>>())).willReturn(response)

        sender().sendAlert("bad-ios-token", "엄빠", "안녕")

        verify(deviceTokenCleaner).deleteByToken("bad-ios-token")
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `alert 푸시에서 APNs 500 오류는 예외를 전파하지 않고 토큰을 유지한다`() {
        val response = mock(HttpResponse::class.java) as HttpResponse<String>
        given(response.statusCode()).willReturn(500)
        given(response.body()).willReturn("""{"reason":"InternalServerError"}""")
        given(httpClient.send(any(HttpRequest::class.java), any<HttpResponse.BodyHandler<String>>())).willReturn(response)

        sender().sendAlert("valid-ios-token", "엄빠", "안녕")

        verifyNoInteractions(deviceTokenCleaner)
    }

    @Test
    fun `설정된 환경이 BadDeviceToken이면 다른 환경으로 한 번 더 보내고 성공하면 토큰을 유지한다`() {
        listOf(false to listOf(SANDBOX, PRODUCTION), true to listOf(PRODUCTION, SANDBOX)).forEach { (production, hosts) ->
            val requests = stubApns({ BAD_DEVICE_TOKEN }, { 200 to "" })

            sender(production).sendVoip("voip-token", mapOf("type" to "CHECK_IN_CALL"), 1234)

            assertEquals(hosts, requests.map { it.uri().host })
            assertEquals(listOf("1234", "1234"), requests.map { it.headers().firstValue("apns-expiration").orElse(null) })
            assertEquals(1, requests.map { it.headers().firstValue("authorization") }.toSet().size)
            assertEquals(requests[0].bodyAsString(), requests[1].bodyAsString())
        }
        verifyNoInteractions(deviceTokenCleaner)
    }

    @Test
    fun `alert도 BadDeviceToken이면 다른 환경으로 한 번 더 보낸다`() {
        val requests = stubApns({ BAD_DEVICE_TOKEN }, { 200 to "" })

        sender().sendAlert("ios-token", "엄빠", "안녕")

        assertEquals(listOf(SANDBOX, PRODUCTION), requests.map { it.uri().host })
        assertEquals(listOf("alert", "alert"), requests.map { it.headers().firstValue("apns-push-type").orElse(null) })
        verifyNoInteractions(deviceTokenCleaner)
    }

    @Test
    fun `두 환경이 모두 BadDeviceToken이면 두 번만 보내고 토큰을 삭제한다`() {
        val requests = stubApns({ BAD_DEVICE_TOKEN }, { BAD_DEVICE_TOKEN })

        sender().sendVoip("bad-token", emptyMap(), 0)

        assertEquals(listOf(SANDBOX, PRODUCTION), requests.map { it.uri().host })
        verify(deviceTokenCleaner).deleteByToken("bad-token")
    }

    @Test
    fun `두 번째 환경이 410이면 토큰을 삭제한다`() {
        val requests = stubApns({ BAD_DEVICE_TOKEN }, { 410 to """{"reason":"Unregistered"}""" })

        sender().sendVoip("expired-token", emptyMap(), 0)

        assertEquals(2, requests.size)
        verify(deviceTokenCleaner).deleteByToken("expired-token")
    }

    @Test
    fun `두 번째 시도가 토큰 무효가 아닌 이유로 실패하면 토큰을 유지한다`() {
        val failures: List<() -> Pair<Int, String>> =
            listOf(
                { 500 to """{"reason":"InternalServerError"}""" },
                { 503 to """{"reason":"ServiceUnavailable"}""" },
                { 429 to """{"reason":"TooManyRequests"}""" },
                { 403 to """{"reason":"InvalidProviderToken"}""" },
                // 한 환경 전용 키로 다른 환경에 보냈을 때의 오류
                { 403 to """{"reason":"BadEnvironmentKeyIdInToken"}""" },
                { throw HttpTimeoutException("request timed out") },
                { throw IOException("connection reset") },
            )
        failures.forEach { failure ->
            val requests = stubApns({ BAD_DEVICE_TOKEN }, failure)

            sender().sendVoip("valid-token", emptyMap(), 0)

            assertEquals(2, requests.size)
        }
        verifyNoInteractions(deviceTokenCleaner)
    }

    @Test
    fun `첫 시도가 BadDeviceToken이 아닌 이유로 실패하면 다시 보내지 않는다`() {
        val failures: List<() -> Pair<Int, String>> =
            listOf(
                { 410 to """{"reason":"Unregistered"}""" },
                { 400 to """{"reason":"DeviceTokenNotForTopic"}""" },
                { 400 to """{"reason":"BadTopic"}""" },
                { 403 to """{"reason":"BadEnvironmentKeyIdInToken"}""" },
                { 429 to """{"reason":"TooManyRequests"}""" },
                { 500 to """{"reason":"InternalServerError"}""" },
                { throw HttpTimeoutException("request timed out") },
            )
        failures.forEach { failure ->
            val requests = stubApns(failure)

            sender().sendVoip("voip-token", emptyMap(), 0)

            assertEquals(1, requests.size)
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `환경별 결과는 로그에 남기고 토큰은 남기지 않는다`(output: CapturedOutput) {
        stubApns({ BAD_DEVICE_TOKEN }, { 200 to "" })
        sender().sendVoip("secret-token", emptyMap(), 0)
        // URI로 만들 수 없는 토큰은 예외 메시지에 주소가 통째로 들어간다.
        sender().sendVoip("secret-token with space", emptyMap(), 0)

        assertTrue(output.all.contains("sandbox"))
        assertTrue(output.all.contains("production"))
        assertFalse(output.all.contains("secret-token"))
    }

    /** 호출 순서대로 응답(상태 코드, 본문)을 돌려주고, 보낸 요청을 모아 반환한다. 준비한 응답보다 많이 보내면 마지막 응답을 반복한다. */
    @Suppress("UNCHECKED_CAST")
    private fun stubApns(vararg replies: () -> Pair<Int, String>): List<HttpRequest> {
        val requests = mutableListOf<HttpRequest>()
        willAnswer {
            requests += it.getArgument<HttpRequest>(0)
            val (status, body) = replies[minOf(requests.size, replies.size) - 1]()
            val response = mock(HttpResponse::class.java) as HttpResponse<String>
            given(response.statusCode()).willReturn(status)
            given(response.body()).willReturn(body)
            response
        }.given(httpClient).send(any(HttpRequest::class.java), any<HttpResponse.BodyHandler<String>>())
        return requests
    }

    private fun HttpRequest.bodyAsString(): String {
        val publisher = bodyPublisher().orElseThrow()
        val output = ByteArrayOutputStream()
        publisher.subscribe(
            object : Flow.Subscriber<ByteBuffer> {
                override fun onSubscribe(subscription: Flow.Subscription) = subscription.request(Long.MAX_VALUE)

                override fun onNext(item: ByteBuffer) {
                    val bytes = ByteArray(item.remaining())
                    item.get(bytes)
                    output.write(bytes)
                }

                override fun onError(throwable: Throwable) = throw throwable

                override fun onComplete() = Unit
            },
        )
        return output.toString(Charsets.UTF_8)
    }

    private companion object {
        const val SANDBOX = "api.sandbox.push.apple.com"
        const val PRODUCTION = "api.push.apple.com"
        val BAD_DEVICE_TOKEN = 400 to """{"reason":"BadDeviceToken"}"""
    }
}
