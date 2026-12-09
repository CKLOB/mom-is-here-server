package com.cklob.momishere.domain.auth.oauth

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import org.springframework.security.oauth2.jwt.BadJwtException
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.time.Duration
import java.time.Instant
import java.util.Date
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IdTokenSupportTest {
    private val providerKey = rsaKeyPair()
    private val audience = "com.cklob.ummawatda"
    private val issuer = "https://kauth.kakao.com"

    private val decoder =
        NimbusJwtDecoder.withPublicKey(providerKey.public as RSAPublicKey).build().apply {
            setJwtValidator(idTokenValidator(issuersOf(OAuthProvider.KAKAO), listOf(audience, "other-client")))
        }

    @Test
    fun `공급자 키로 서명한 올바른 토큰은 통과한다`() {
        val jwt = decoder.decode(token(claims()))

        assertEquals("12345", jwt.subject)
    }

    @Test
    fun `aud가 문자열 하나여도 허용 목록에 있으면 통과한다`() {
        val jwt = decoder.decode(token(claims().audience(audience).build()))

        assertEquals("12345", jwt.subject)
    }

    @Test
    fun `다른 앱에 발급된 토큰은 거부한다`() {
        assertFailsWith<BadJwtException> { decoder.decode(token(claims().audience("someone-else").build())) }
    }

    @Test
    fun `다른 발급자의 토큰은 거부한다`() {
        assertFailsWith<BadJwtException> { decoder.decode(token(claims().issuer("https://accounts.google.com").build())) }
    }

    @Test
    fun `만료된 토큰은 거부한다`() {
        val expired = claims().expirationTime(Date.from(Instant.now().minus(Duration.ofMinutes(5)))).build()

        assertFailsWith<BadJwtException> { decoder.decode(token(expired)) }
    }

    @Test
    fun `다른 키로 서명한 토큰은 거부한다`() {
        assertFailsWith<BadJwtException> { decoder.decode(token(claims(), rsaKeyPair())) }
    }

    @Test
    fun `Google은 두 가지 iss 형식을 모두 받는다`() {
        val google = issuersOf(OAuthProvider.GOOGLE)

        assertTrue("https://accounts.google.com" in google)
        assertTrue("accounts.google.com" in google)
    }

    @Test
    fun `nonce를 보내지 않으면 확인하지 않는다`() {
        assertTrue(nonceMatches(null, "anything"))
        assertTrue(nonceMatches(null, null))
    }

    @Test
    fun `토큰의 nonce가 원문 nonce의 SHA-256 hex와 같아야 한다`() {
        val raw = "raw-nonce-value"

        assertTrue(nonceMatches(raw, sha256Hex(raw)))
        assertFalse(nonceMatches(raw, raw))
        assertFalse(nonceMatches(raw, null))
    }

    @Test
    fun `다시 로그인한 토큰은 허용 시간 안에 발급돼야 한다`() {
        val now = Instant.parse("2026-12-09T00:10:00Z")
        val maxAge = Duration.ofMinutes(5)

        assertTrue(isFreshlyIssued(now.minus(Duration.ofMinutes(5)), maxAge, now))
        assertFalse(isFreshlyIssued(now.minus(Duration.ofMinutes(6)), maxAge, now))
        assertFalse(isFreshlyIssued(null, maxAge, now))
    }

    @Test
    fun `닉네임은 앱이 보낸 이름, 공급자 이름, 기본값 순으로 고른다`() {
        assertEquals("민지", resolveNickname(" 민지 ", "Minji Kim"))
        assertEquals("Minji Kim", resolveNickname("  ", "Minji Kim"))
        assertEquals(DEFAULT_NICKNAME, resolveNickname(null, null))
        assertEquals(50, resolveNickname("가".repeat(60), null).length)
    }

    private fun claims(): JWTClaimsSet.Builder =
        JWTClaimsSet
            .Builder()
            .issuer(issuer)
            .subject("12345")
            .audience(listOf(audience))
            .issueTime(Date())
            .expirationTime(Date.from(Instant.now().plus(Duration.ofMinutes(10))))

    private fun token(
        claims: JWTClaimsSet.Builder,
        key: KeyPair = providerKey,
    ) = token(claims.build(), key)

    private fun token(
        claims: JWTClaimsSet,
        key: KeyPair = providerKey,
    ): String =
        SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims)
            .apply { sign(RSASSASigner(key.private)) }
            .serialize()

    private fun rsaKeyPair(): KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
}
