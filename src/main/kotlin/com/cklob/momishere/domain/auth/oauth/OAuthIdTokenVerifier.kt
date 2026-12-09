package com.cklob.momishere.domain.auth.oauth

import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.security.oauth2.jwt.BadJwtException
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtException
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.stereotype.Component
import org.springframework.web.client.RestTemplate
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** 공급자 ID 토큰에서 꺼낸 사용자. subject가 공급자 안의 사용자 ID다. */
data class OAuthIdentity(
    val provider: OAuthProvider,
    val subject: String,
    val email: String?,
    val name: String?,
    val issuedAt: Instant?,
)

/**
 * 앱이 공급자 SDK로 받은 ID 토큰(OIDC)을 공급자 공개키(JWKS)로 검증한다.
 * 공개키는 NimbusJwtDecoder가 캐시하고, 모르는 kid가 오면 다시 받아 온다.
 */
@Component
class OAuthIdTokenVerifier(
    private val properties: OAuthProperties,
) {
    private val decoders = ConcurrentHashMap<OAuthProvider, JwtDecoder>()
    private val jwkSetRestOperations =
        RestTemplate(
            SimpleClientHttpRequestFactory().apply {
                setConnectTimeout(properties.timeout)
                setReadTimeout(properties.timeout)
            },
        )

    fun verify(
        provider: OAuthProvider,
        idToken: String,
        rawNonce: String? = null,
    ): OAuthIdentity = verifyIdToken(provider, idToken, rawNonce, decoderOf(provider))

    private fun decoderOf(provider: OAuthProvider): JwtDecoder {
        val (clientIds, jwkSetUri) =
            when (provider) {
                OAuthProvider.GOOGLE -> properties.google.clientIds to properties.google.jwkSetUri
                OAuthProvider.KAKAO -> properties.kakao.clientIds to properties.kakao.jwkSetUri
                OAuthProvider.APPLE -> properties.apple.clientIds to properties.apple.jwkSetUri
            }
        if (clientIds.isEmpty()) {
            log.warn("OAuth client ids for {} are not set", provider)
            throw ExpectedException("지금은 이 방법으로 로그인할 수 없습니다.", HttpStatus.SERVICE_UNAVAILABLE)
        }
        return decoders.computeIfAbsent(provider) {
            NimbusJwtDecoder.withJwkSetUri(jwkSetUri).restOperations(jwkSetRestOperations).build().apply {
                setJwtValidator(idTokenValidator(issuersOf(provider), clientIds))
            }
        }
    }

}

private val log = LoggerFactory.getLogger(OAuthIdTokenVerifier::class.java)

/** 서명·iss·aud·만료는 decoder가, nonce는 여기서 확인한다. 토큰 문제는 401, 공개키를 못 받아 온 경우는 503이다. */
internal fun verifyIdToken(
    provider: OAuthProvider,
    idToken: String,
    rawNonce: String?,
    decoder: JwtDecoder,
): OAuthIdentity {
    val jwt =
        try {
            decoder.decode(idToken)
        } catch (e: BadJwtException) {
            log.info("Rejected {} id token: {}", provider, e.message)
            throw invalidToken()
        } catch (e: JwtException) {
            log.warn("Failed to verify {} id token", provider, e)
            throw ExpectedException("로그인 확인이 잠시 지연되고 있습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.SERVICE_UNAVAILABLE)
        }
    if (!nonceMatches(rawNonce, jwt.getClaimAsString("nonce"))) {
        log.info("Rejected {} id token: nonce mismatch", provider)
        throw invalidToken()
    }
    return OAuthIdentity(
        provider = provider,
        subject = jwt.subject ?: throw invalidToken(),
        email = jwt.getClaimAsString("email"),
        // Google은 name, 카카오는 nickname. Apple 토큰에는 이름이 없다.
        name = jwt.getClaimAsString("name") ?: jwt.getClaimAsString("nickname"),
        issuedAt = jwt.issuedAt,
    )
}

private fun invalidToken() = ExpectedException("로그인 정보를 확인하지 못했습니다. 다시 로그인해 주세요.", HttpStatus.UNAUTHORIZED)
