package com.cklob.momishere.domain.auth.oauth

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtClaimNames
import org.springframework.security.oauth2.jwt.JwtClaimValidator
import org.springframework.security.oauth2.jwt.JwtTimestampValidator
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant

/** 공급자마다 ID 토큰의 iss로 받아들일 값. Google은 두 형식을 모두 쓴다. */
fun issuersOf(provider: OAuthProvider): Set<String> =
    when (provider) {
        OAuthProvider.GOOGLE -> setOf("https://accounts.google.com", "accounts.google.com")
        OAuthProvider.KAKAO -> setOf("https://kauth.kakao.com")
        OAuthProvider.APPLE -> setOf("https://appleid.apple.com")
    }

/** 만료(exp·nbf), 발급자(iss), 대상 앱(aud)을 확인한다. 서명은 디코더가 공급자 공개키로 확인한다. */
fun idTokenValidator(
    issuers: Set<String>,
    audiences: Collection<String>,
): OAuth2TokenValidator<Jwt> =
    DelegatingOAuth2TokenValidator(
        JwtTimestampValidator(),
        JwtClaimValidator<Any?>(JwtClaimNames.ISS) { it != null && it.toString() in issuers },
        JwtClaimValidator<Collection<String>?>(JwtClaimNames.AUD) { aud -> aud != null && aud.any { it in audiences } },
    )

/**
 * 앱은 원문 nonce를 SHA-256 hex로 바꿔 공급자에 넘기고, 원문을 서버에 보낸다.
 * 원문을 보냈으면 토큰의 nonce가 그 해시와 같아야 한다. 보내지 않았으면 확인하지 않는다.
 */
fun nonceMatches(
    rawNonce: String?,
    tokenNonce: String?,
): Boolean = rawNonce.isNullOrEmpty() || tokenNonce == sha256Hex(rawNonce)

fun sha256Hex(value: String): String =
    MessageDigest
        .getInstance("SHA-256")
        .digest(value.toByteArray())
        .joinToString("") { "%02x".format(it) }

/** 다시 로그인한 ID 토큰이 방금(maxAge 안) 발급됐는지. iat가 없으면 받아들이지 않는다. */
fun isFreshlyIssued(
    issuedAt: Instant?,
    maxAge: Duration,
    now: Instant = Instant.now(),
): Boolean = issuedAt != null && !issuedAt.isBefore(now.minus(maxAge))

const val DEFAULT_NICKNAME = "회원"
private const val NICKNAME_MAX_LENGTH = 50

/** 앱이 보낸 이름 → 공급자 토큰의 이름 → 기본값 순으로 고른다. */
fun resolveNickname(
    requested: String?,
    fromProvider: String?,
): String =
    listOf(requested, fromProvider)
        .firstNotNullOfOrNull { it?.trim()?.takeIf(String::isNotEmpty) }
        ?.take(NICKNAME_MAX_LENGTH)
        ?: DEFAULT_NICKNAME
