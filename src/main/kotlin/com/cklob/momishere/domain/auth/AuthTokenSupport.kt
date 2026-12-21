package com.cklob.momishere.domain.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

private val secureRandom = SecureRandom()

/** 서버에 저장할 refresh token 원문. 충돌 걱정 없는 무작위 바이트를 URL-safe 문자열로 만든다. */
fun generateRefreshTokenValue(): String {
    val bytes = ByteArray(32)
    secureRandom.nextBytes(bytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

/** refresh token은 이미 고엔트로피라 BCrypt 없이 SHA-256 해시를 저장소 키로 쓴다. */
fun hashToken(token: String): String =
    MessageDigest
        .getInstance("SHA-256")
        .digest(token.toByteArray())
        .joinToString("") { "%02x".format(it) }
