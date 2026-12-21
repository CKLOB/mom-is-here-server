package com.cklob.momishere.domain.notification

import com.fasterxml.jackson.databind.ObjectMapper
import io.jsonwebtoken.Jwts
import org.mockito.ArgumentMatchers.any
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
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
}
