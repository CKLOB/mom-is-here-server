package com.cklob.momishere.domain.notification

import com.fasterxml.jackson.databind.ObjectMapper
import io.jsonwebtoken.Jwts
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.PrivateKey
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Date
import java.util.concurrent.atomic.AtomicReference

/**
 * APNs HTTP/2 + .p8 토큰 인증(JWT ES256)으로 iOS VoIP(PushKit) 푸시를 발송한다 (docs/setup/apns-voip.md).
 *
 * - APNs 권장에 따라 provider JWT는 최대 45분 동안 재사용한다.
 * - 410(Unregistered) 또는 400(BadDeviceToken·DeviceTokenNotForTopic)이면 만료·무효 토큰으로 보고 삭제한다.
 * - 발송 실패 시 예외를 전파하지 않아 다른 기기·회원 발송을 막지 않는다.
 */
class ApnsVoipPushSender(
    private val keyId: String,
    private val teamId: String,
    private val privateKey: PrivateKey,
    private val topic: String,
    private val production: Boolean,
    private val deviceTokenCleaner: DeviceTokenCleaner,
    private val objectMapper: ObjectMapper,
    private val httpClient: HttpClient = defaultHttpClient(),
    private val clock: Clock = Clock.systemUTC(),
) : VoipPushSender {
    private val log = LoggerFactory.getLogger(javaClass)
    private val cachedToken = AtomicReference<CachedProviderToken?>(null)

    override fun sendVoip(
        token: String,
        payload: Map<String, String>,
        expirationEpochSeconds: Long,
    ) {
        try {
            val request = buildRequest(token, payload, expirationEpochSeconds)
            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
            val status = response.statusCode()
            if (status == 200) return

            val body = response.body().orEmpty()
            if (isInvalidTokenResponse(status, body)) {
                log.info("Removing invalid APNs VoIP token: status={} body={}", status, body)
                deleteInvalidToken(token)
                return
            }
            log.warn("APNs VoIP push failed: status={} body={}", status, body)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            log.warn("APNs VoIP push interrupted")
        } catch (e: Exception) {
            log.warn("Unexpected error while sending APNs VoIP push", e)
        }
    }

    internal fun buildRequest(
        token: String,
        payload: Map<String, String>,
        expirationEpochSeconds: Long,
    ): HttpRequest {
        val host = if (production) PROD_HOST else SANDBOX_HOST
        val jwt = providerToken(clock.instant())
        val jsonBody = objectMapper.writeValueAsString(payload)
        return HttpRequest
            .newBuilder()
            .uri(URI.create("https://$host/3/device/$token"))
            .timeout(REQUEST_TIMEOUT)
            .header("authorization", "bearer $jwt")
            .header("apns-topic", topic)
            .header("apns-push-type", "voip")
            .header("apns-priority", "10")
            .header("apns-expiration", expirationEpochSeconds.coerceAtLeast(0L).toString())
            .header("content-type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
            .build()
    }

    internal fun providerToken(now: Instant): String {
        val current = cachedToken.get()
        if (current != null && now.isBefore(current.issuedAt.plus(TOKEN_TTL))) {
            return current.jwt
        }
        val jwt =
            Jwts
                .builder()
                .header()
                .keyId(keyId)
                .and()
                .issuer(teamId)
                .issuedAt(Date.from(now))
                .signWith(privateKey, Jwts.SIG.ES256)
                .compact()
        cachedToken.set(CachedProviderToken(jwt, now))
        return jwt
    }

    private fun isInvalidTokenResponse(
        status: Int,
        body: String,
    ): Boolean {
        if (status == 410) return true
        if (status == 400) {
            return INVALID_TOKEN_REASONS.any { body.contains(it) }
        }
        return false
    }

    private fun deleteInvalidToken(token: String) {
        try {
            deviceTokenCleaner.deleteByToken(token)
        } catch (e: Exception) {
            log.warn("Failed to delete invalid APNs VoIP token", e)
        }
    }

    private data class CachedProviderToken(
        val jwt: String,
        val issuedAt: Instant,
    )

    companion object {
        const val PROD_HOST = "api.push.apple.com"
        const val SANDBOX_HOST = "api.sandbox.push.apple.com"
        val TOKEN_TTL: Duration = Duration.ofMinutes(45)
        private val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(5)
        private val REQUEST_TIMEOUT: Duration = Duration.ofSeconds(10)
        private val INVALID_TOKEN_REASONS = listOf("BadDeviceToken", "DeviceTokenNotForTopic")

        fun defaultHttpClient(): HttpClient =
            HttpClient
                .newBuilder()
                .version(HttpClient.Version.HTTP_2)
                .connectTimeout(CONNECT_TIMEOUT)
                .build()
    }
}
