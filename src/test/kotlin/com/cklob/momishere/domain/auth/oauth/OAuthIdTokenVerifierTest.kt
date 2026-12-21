package com.cklob.momishere.domain.auth.oauth

import com.cklob.momishere.global.exception.ExpectedException
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import org.springframework.http.HttpStatus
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

class OAuthIdTokenVerifierTest {
    private val providerKey = rsaKeyPair()
    private val audience = "apple-bundle-id"

    private val decoder =
        NimbusJwtDecoder.withPublicKey(providerKey.public as RSAPublicKey).build().apply {
            setJwtValidator(idTokenValidator(issuersOf(OAuthProvider.APPLE), listOf(audience)))
        }

    @Test
    fun `올바른 토큰이면 공급자 사용자를 돌려준다`() {
        val identity = verifyIdToken(OAuthProvider.APPLE, token(claims().claim("email", "a@b.c").build()), null, decoder)

        assertEquals(OAuthProvider.APPLE, identity.provider)
        assertEquals("apple-sub", identity.subject)
        assertEquals("a@b.c", identity.email)
    }

    @Test
    fun `다른 앱에 발급된 토큰은 401이다`() {
        assertUnauthorized(token(claims().audience("other-app").build()))
    }

    @Test
    fun `만료된 토큰은 401이다`() {
        assertUnauthorized(token(claims().expirationTime(Date.from(Instant.now().minus(Duration.ofMinutes(5)))).build()))
    }

    @Test
    fun `위조 서명 토큰은 401이다`() {
        assertUnauthorized(token(claims().build(), rsaKeyPair()))
    }

    @Test
    fun `nonce가 다르면 401이다`() {
        assertUnauthorized(token(claims().claim("nonce", sha256Hex("other")).build()), rawNonce = "mine")
    }

    @Test
    fun `nonce가 원문의 해시와 같으면 통과한다`() {
        val identity = verifyIdToken(OAuthProvider.APPLE, token(claims().claim("nonce", sha256Hex("mine")).build()), "mine", decoder)

        assertEquals("apple-sub", identity.subject)
    }

    private fun assertUnauthorized(
        idToken: String,
        rawNonce: String? = null,
    ) {
        val e = assertFailsWith<ExpectedException> { verifyIdToken(OAuthProvider.APPLE, idToken, rawNonce, decoder) }
        assertEquals(HttpStatus.UNAUTHORIZED, e.status)
    }

    private fun claims(): JWTClaimsSet.Builder =
        JWTClaimsSet
            .Builder()
            .issuer("https://appleid.apple.com")
            .subject("apple-sub")
            .audience(audience)
            .issueTime(Date())
            .expirationTime(Date.from(Instant.now().plus(Duration.ofMinutes(10))))

    private fun token(
        claims: JWTClaimsSet,
        key: KeyPair = providerKey,
    ): String =
        SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims)
            .apply { sign(RSASSASigner(key.private)) }
            .serialize()

    private fun rsaKeyPair(): KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
}
