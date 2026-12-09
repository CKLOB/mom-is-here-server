package com.cklob.momishere.domain.auth

import com.cklob.momishere.domain.auth.oauth.AppleAuthClient
import com.cklob.momishere.domain.auth.oauth.AppleProperties
import com.cklob.momishere.domain.auth.oauth.AppleRefreshTokenCipher
import com.cklob.momishere.domain.auth.oauth.OAuthAccount
import com.cklob.momishere.domain.auth.oauth.OAuthAccountRepository
import com.cklob.momishere.domain.auth.oauth.OAuthIdTokenVerifier
import com.cklob.momishere.domain.auth.oauth.OAuthIdentity
import com.cklob.momishere.domain.auth.oauth.OAuthProperties
import com.cklob.momishere.domain.auth.oauth.OAuthProvider
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.security.JwtProperties
import com.cklob.momishere.global.security.JwtProvider
import org.mockito.ArgumentMatchers.any
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import java.time.Duration
import java.time.Instant
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AuthServiceImplTest {
    private val memberRepository = mock(MemberRepository::class.java)
    private val oauthAccountRepository = mock(OAuthAccountRepository::class.java)
    private val verifier = mock(OAuthIdTokenVerifier::class.java)
    private val jwtProperties = JwtProperties("test-secret-key-for-jwt-provider-unit-test-only-32bytes", 30, 14)
    private val appleAuthClient = mock(AppleAuthClient::class.java)
    private val appleRefreshTokenCipher = cipherOf(Base64.getEncoder().encodeToString(ByteArray(32) { 1 }))
    private val service = serviceWith(appleRefreshTokenCipher)

    private fun cipherOf(key: String) = AppleRefreshTokenCipher(OAuthProperties(apple = AppleProperties(refreshTokenKey = key)))

    private fun serviceWith(cipher: AppleRefreshTokenCipher) =
        AuthServiceImpl(
            memberRepository = memberRepository,
            refreshTokenRepository = mock(RefreshTokenRepository::class.java),
            oauthAccountRepository = oauthAccountRepository,
            oauthIdTokenVerifier = verifier,
            oauthProperties = OAuthProperties(reauthMaxAge = Duration.ofMinutes(5)),
            appleAuthClient = appleAuthClient,
            appleRefreshTokenCipher = cipher,
            jwtProvider = JwtProvider(jwtProperties),
            jwtProperties = jwtProperties,
            eventPublisher = mock(ApplicationEventPublisher::class.java),
        )

    @Test
    fun `Apple refresh token은 암호화해서 저장한다`() {
        val account = account(7L, OAuthProvider.APPLE, "a-1")
        given(verifier.verify(OAuthProvider.APPLE, "token", null)).willReturn(identity(OAuthProvider.APPLE, "a-1"))
        given(oauthAccountRepository.findByProviderAndSubject(OAuthProvider.APPLE, "a-1")).willReturn(account)
        given(appleAuthClient.exchangeCode("code")).willReturn("apple-refresh-token")

        service.loginWithOAuth(OAuthLoginReqDto(provider = OAuthProvider.APPLE, idToken = "token", authorizationCode = "code"))

        val stored = requireNotNull(account.appleRefreshToken)
        assertFalse(stored.contains("apple-refresh-token"))
        assertEquals("apple-refresh-token", appleRefreshTokenCipher.decrypt(stored))
    }

    @Test
    fun `암호화 키가 없으면 Apple refresh token을 저장하지 않고 로그인은 된다`() {
        val account = account(7L, OAuthProvider.APPLE, "a-1")
        given(verifier.verify(OAuthProvider.APPLE, "token", null)).willReturn(identity(OAuthProvider.APPLE, "a-1"))
        given(oauthAccountRepository.findByProviderAndSubject(OAuthProvider.APPLE, "a-1")).willReturn(account)

        val res =
            serviceWith(cipherOf(""))
                .loginWithOAuth(OAuthLoginReqDto(provider = OAuthProvider.APPLE, idToken = "token", authorizationCode = "code"))

        assertTrue(res.accessToken.isNotBlank())
        assertNull(account.appleRefreshToken)
        verify(appleAuthClient, never()).exchangeCode("code")
    }

    @Test
    fun `처음 보는 공급자 계정이면 회원을 만들고 newMember가 true다`() {
        given(verifier.verify(OAuthProvider.KAKAO, "token", null)).willReturn(identity(OAuthProvider.KAKAO, "k-1"))
        given(memberRepository.save(any(Member::class.java))).willAnswer {
            val m = it.getArgument<Member>(0)
            Member(email = m.email, nickname = m.nickname, id = 7L)
        }
        given(oauthAccountRepository.save(any(OAuthAccount::class.java))).willAnswer { it.getArgument<OAuthAccount>(0) }

        val res = service.loginWithOAuth(OAuthLoginReqDto(provider = OAuthProvider.KAKAO, idToken = "token"))

        assertTrue(res.newMember)
        assertTrue(res.accessToken.isNotBlank())
        verify(oauthAccountRepository).save(any(OAuthAccount::class.java))
    }

    @Test
    fun `이미 있는 공급자 계정이면 회원을 만들지 않고 newMember가 false다`() {
        given(verifier.verify(OAuthProvider.GOOGLE, "token", null)).willReturn(identity(OAuthProvider.GOOGLE, "g-1"))
        given(
            oauthAccountRepository.findByProviderAndSubject(OAuthProvider.GOOGLE, "g-1"),
        ).willReturn(account(7L, OAuthProvider.GOOGLE, "g-1"))

        val res = service.loginWithOAuth(OAuthLoginReqDto(provider = OAuthProvider.GOOGLE, idToken = "token"))

        assertFalse(res.newMember)
        verify(memberRepository, never()).save(any(Member::class.java))
    }

    @Test
    fun `다시 로그인한 토큰이 이 회원의 공급자 계정이고 방금 발급됐으면 통과한다`() {
        given(verifier.verify(OAuthProvider.APPLE, "fresh", null)).willReturn(identity(OAuthProvider.APPLE, "a-1"))
        given(
            oauthAccountRepository.findByProviderAndSubject(OAuthProvider.APPLE, "a-1"),
        ).willReturn(account(7L, OAuthProvider.APPLE, "a-1"))

        service.verifyReauthentication(7L, OAuthProvider.APPLE, "fresh")
    }

    @Test
    fun `다른 회원의 공급자 계정이면 401이다`() {
        given(verifier.verify(OAuthProvider.APPLE, "other", null)).willReturn(identity(OAuthProvider.APPLE, "a-2"))
        given(
            oauthAccountRepository.findByProviderAndSubject(OAuthProvider.APPLE, "a-2"),
        ).willReturn(account(8L, OAuthProvider.APPLE, "a-2"))

        assertUnauthorized { service.verifyReauthentication(7L, OAuthProvider.APPLE, "other") }
    }

    @Test
    fun `가입하지 않은 공급자 계정이면 401이다`() {
        given(verifier.verify(OAuthProvider.KAKAO, "new", null)).willReturn(identity(OAuthProvider.KAKAO, "k-9"))

        assertUnauthorized { service.verifyReauthentication(7L, OAuthProvider.KAKAO, "new") }
    }

    @Test
    fun `오래전에 발급된 토큰이면 401이다`() {
        given(verifier.verify(OAuthProvider.APPLE, "old", null))
            .willReturn(identity(OAuthProvider.APPLE, "a-1", Instant.now().minus(Duration.ofMinutes(10))))
        given(
            oauthAccountRepository.findByProviderAndSubject(OAuthProvider.APPLE, "a-1"),
        ).willReturn(account(7L, OAuthProvider.APPLE, "a-1"))

        assertUnauthorized { service.verifyReauthentication(7L, OAuthProvider.APPLE, "old") }
    }

    private fun assertUnauthorized(block: () -> Unit) {
        assertEquals(HttpStatus.UNAUTHORIZED, assertFailsWith<ExpectedException> { block() }.status)
    }

    private fun identity(
        provider: OAuthProvider,
        subject: String,
        issuedAt: Instant = Instant.now(),
    ) = OAuthIdentity(provider = provider, subject = subject, email = "same@example.com", name = null, issuedAt = issuedAt)

    private fun account(
        memberId: Long,
        provider: OAuthProvider,
        subject: String,
    ) = OAuthAccount(memberId = memberId, provider = provider, subject = subject)
}
