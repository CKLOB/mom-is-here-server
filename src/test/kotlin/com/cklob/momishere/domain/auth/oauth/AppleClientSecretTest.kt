package com.cklob.momishere.domain.auth.oauth

import io.jsonwebtoken.Jwts
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals

class AppleClientSecretTest {
    private val keyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    private val pem =
        "-----BEGIN PRIVATE KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(keyPair.private.encoded) +
            "\n-----END PRIVATE KEY-----"

    @Test
    fun `p8 PEM을 읽는다`() {
        assertEquals(keyPair.private, parseApplePrivateKey(pem))
    }

    @Test
    fun `환경 변수로 넣어 줄바꿈이 백슬래시 n 글자여도 읽는다`() {
        assertEquals(keyPair.private, parseApplePrivateKey(pem.replace("\n", "\\n")))
    }

    @Test
    fun `client secret은 Apple이 요구하는 헤더와 클레임으로 서명된다`() {
        val now = Instant.now()

        val secret = createAppleClientSecret("TEAM123456", "KEY1234567", "com.cklob.ummawatda", keyPair.private, now)

        val parsed =
            Jwts
                .parser()
                .verifyWith(keyPair.public)
                .build()
                .parseSignedClaims(secret)
        assertEquals("KEY1234567", parsed.header.keyId)
        assertEquals("ES256", parsed.header.algorithm)
        assertEquals("TEAM123456", parsed.payload.issuer)
        assertEquals("com.cklob.ummawatda", parsed.payload.subject)
        assertEquals(setOf(APPLE_AUDIENCE), parsed.payload.audience)
        assertEquals(
            now.epochSecond + 300,
            parsed.payload.expiration
                .toInstant()
                .epochSecond,
        )
    }
}
