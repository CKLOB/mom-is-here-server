package com.cklob.momishere.domain.auth.oauth

import io.jsonwebtoken.Jwts
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.Date

const val APPLE_AUDIENCE = "https://appleid.apple.com"
private val CLIENT_SECRET_TTL: Duration = Duration.ofMinutes(5)

/** Sign in with Apple 키(.p8, PKCS#8 PEM)를 읽는다. 환경 변수로 넣느라 줄바꿈이 \n 글자로 들어와도 읽는다. */
fun parseApplePrivateKey(pem: String): PrivateKey {
    val base64 =
        pem
            .replace("\\n", "\n")
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .filterNot(Char::isWhitespace)
    return KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)))
}

/**
 * Apple 토큰 API(/auth/token, /auth/revoke)의 client_secret. ES256으로 서명한 짧은 JWT다.
 * Apple 문서는 aud를 배열이 아닌 문자열 하나로 적는다. jjwt는 배열을 권해 single()을 deprecated로 두었다.
 */
@Suppress("DEPRECATION")
fun createAppleClientSecret(
    teamId: String,
    keyId: String,
    clientId: String,
    privateKey: PrivateKey,
    now: Instant = Instant.now(),
): String =
    Jwts
        .builder()
        .header()
        .keyId(keyId)
        .and()
        .issuer(teamId)
        .subject(clientId)
        .audience()
        .single(APPLE_AUDIENCE)
        .issuedAt(Date.from(now))
        .expiration(Date.from(now.plus(CLIENT_SECRET_TTL)))
        .signWith(privateKey, Jwts.SIG.ES256)
        .compact()
