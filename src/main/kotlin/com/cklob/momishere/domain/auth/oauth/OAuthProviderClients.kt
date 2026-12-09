package com.cklob.momishere.domain.auth.oauth

import com.fasterxml.jackson.databind.JsonNode
import org.slf4j.LoggerFactory
import org.springframework.http.MediaType
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException

/**
 * Apple 토큰 API. 로그인 때 받은 authorization code를 refresh token으로 바꿔 두고, 탈퇴할 때 그 토큰을 철회한다.
 * App Store 심사 기준 5.1.1(v): Apple 로그인을 쓰는 앱은 계정을 지울 때 토큰을 철회해야 한다.
 * 키가 설정되지 않았거나 Apple이 실패해도 로그인·탈퇴는 막지 않는다. 로그로 남긴다.
 */
@Component
class AppleAuthClient(
    builder: RestClient.Builder,
    private val properties: OAuthProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val apple = properties.apple
    private val restClient =
        builder
            .baseUrl(apple.baseUrl)
            .requestFactory(JdkClientHttpRequestFactory().apply { setReadTimeout(properties.timeout) })
            .build()

    /** refresh token을 돌려준다. 키가 없거나 교환에 실패하면 null이다. */
    fun exchangeCode(authorizationCode: String): String? {
        if (!apple.signInKeyConfigured) {
            log.warn("Apple sign-in key is not set. Skipping authorization code exchange")
            return null
        }
        val form =
            formOf(
                "client_id" to clientId(),
                "client_secret" to clientSecret(),
                "code" to authorizationCode,
                "grant_type" to "authorization_code",
            )
        return try {
            restClient
                .post()
                .uri("/auth/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(JsonNode::class.java)
                ?.path("refresh_token")
                ?.asText()
                ?.takeIf { it.isNotBlank() }
        } catch (e: RestClientResponseException) {
            log.warn("Apple code exchange failed status={} body={}", e.statusCode.value(), e.responseBodyAsString.take(300))
            null
        } catch (e: RestClientException) {
            log.warn("Apple code exchange failed", e)
            null
        }
    }

    /** 실패하면 false. 이미 철회된 토큰도 Apple은 200으로 응답한다. */
    fun revoke(refreshToken: String): Boolean {
        if (!apple.signInKeyConfigured) {
            log.warn("Apple sign-in key is not set. Skipping token revocation")
            return false
        }
        val form =
            formOf(
                "client_id" to clientId(),
                "client_secret" to clientSecret(),
                "token" to refreshToken,
                "token_type_hint" to "refresh_token",
            )
        return try {
            restClient
                .post()
                .uri("/auth/revoke")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .toBodilessEntity()
            true
        } catch (e: RestClientException) {
            log.error("Apple token revocation failed", e)
            false
        }
    }

    private fun clientId() = apple.clientIds.first()

    private fun clientSecret() = createAppleClientSecret(apple.teamId, apple.keyId, clientId(), parseApplePrivateKey(apple.privateKey))
}

/** 카카오 연결 끊기. 어드민 키로 공급자 사용자 ID(sub)의 앱 연결을 끊는다. */
@Component
class KakaoAuthClient(
    builder: RestClient.Builder,
    private val properties: OAuthProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val restClient =
        builder
            .baseUrl(properties.kakao.apiBaseUrl)
            .requestFactory(JdkClientHttpRequestFactory().apply { setReadTimeout(properties.timeout) })
            .build()

    /** 실패하면 false. */
    fun unlink(subject: String): Boolean {
        val adminKey = properties.kakao.adminKey
        if (adminKey.isBlank()) {
            log.warn("KAKAO_ADMIN_KEY is not set. Skipping Kakao unlink")
            return false
        }
        return try {
            restClient
                .post()
                .uri("/v1/user/unlink")
                .header("Authorization", "KakaoAK $adminKey")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(formOf("target_id_type" to "user_id", "target_id" to subject))
                .retrieve()
                .toBodilessEntity()
            true
        } catch (e: RestClientException) {
            log.error("Kakao unlink failed subject={}", subject, e)
            false
        }
    }
}

private fun formOf(vararg pairs: Pair<String, String>) =
    LinkedMultiValueMap<String, String>().apply {
        pairs.forEach { (k, v) -> add(k, v) }
    }
