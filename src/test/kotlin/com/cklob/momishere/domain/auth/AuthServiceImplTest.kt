package com.cklob.momishere.domain.auth

import com.cklob.momishere.domain.ai.voiceclone.VoiceDeletionWorker
import com.cklob.momishere.domain.auth.oauth.AppleAuthClient
import com.cklob.momishere.domain.auth.oauth.AppleProperties
import com.cklob.momishere.domain.auth.oauth.AppleRefreshTokenCipher
import com.cklob.momishere.domain.auth.oauth.OAuthAccount
import com.cklob.momishere.domain.auth.oauth.OAuthAccountRepository
import com.cklob.momishere.domain.auth.oauth.OAuthIdTokenVerifier
import com.cklob.momishere.domain.auth.oauth.OAuthIdentity
import com.cklob.momishere.domain.auth.oauth.OAuthProperties
import com.cklob.momishere.domain.auth.oauth.OAuthProvider
import com.cklob.momishere.domain.auth.oauth.OAuthUnlinkOnWithdrawal
import com.cklob.momishere.global.InMemoryTransactionManager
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
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AuthServiceImplTest {
    private val memberRepository = mock(MemberRepository::class.java)
    private val oauthAccountRepository = mock(OAuthAccountRepository::class.java)
    private val verifier = mock(OAuthIdTokenVerifier::class.java)
    private val jwtProperties = JwtProperties("test-secret-key-for-jwt-provider-unit-test-only-32bytes", 30, 14)
    private val refreshTokenStore = FakeRefreshTokenStore()
    private val appleAuthClient = mock(AppleAuthClient::class.java)
    private val appleRefreshTokenCipher = cipherOf(Base64.getEncoder().encodeToString(ByteArray(32) { 1 }))
    private val service = serviceWith(appleRefreshTokenCipher)

    private fun cipherOf(key: String) = AppleRefreshTokenCipher(OAuthProperties(apple = AppleProperties(refreshTokenKey = key)))

    private fun serviceWith(cipher: AppleRefreshTokenCipher) =
        AuthServiceImpl(
            memberRepository = memberRepository,
            refreshTokenStore = refreshTokenStore,
            oauthAccountRepository = oauthAccountRepository,
            oauthIdTokenVerifier = verifier,
            oauthProperties = OAuthProperties(reauthMaxAge = Duration.ofMinutes(5)),
            appleAuthClient = appleAuthClient,
            appleRefreshTokenCipher = cipher,
            jwtProvider = JwtProvider(jwtProperties),
            jwtProperties = jwtProperties,
            eventPublisher = mock(ApplicationEventPublisher::class.java),
            oauthUnlinkOnWithdrawal = mock(OAuthUnlinkOnWithdrawal::class.java),
            voiceDeletionWorker = mock(VoiceDeletionWorker::class.java),
            transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
        )

    @Test
    fun `Apple refresh token은 암호화해서 저장한다`() {
        val account = account(7L, OAuthProvider.APPLE, "a-1")
        given(verifier.verify(OAuthProvider.APPLE, "token", null)).willReturn(identity(OAuthProvider.APPLE, "a-1"))
        given(oauthAccountRepository.findByProviderAndSubject(OAuthProvider.APPLE, "a-1")).willReturn(account)
        given(memberRepository.findById(7L)).willReturn(Optional.of(member(7L)))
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
        given(memberRepository.findById(7L)).willReturn(Optional.of(member(7L)))

        val res =
            serviceWith(cipherOf(""))
                .loginWithOAuth(OAuthLoginReqDto(provider = OAuthProvider.APPLE, idToken = "token", authorizationCode = "code"))

        assertTrue(res.accessToken.isNotBlank())
        assertNull(account.appleRefreshToken)
        verify(appleAuthClient, never()).exchangeCode("code")
    }

    @Test
    fun `처음 보는 공급자 계정이면 회원을 만들고 newMember가 true이고 onboardingCompletedAt은 null이다`() {
        given(verifier.verify(OAuthProvider.KAKAO, "token", null)).willReturn(identity(OAuthProvider.KAKAO, "k-1"))
        given(memberRepository.save(any(Member::class.java))).willAnswer {
            val m = it.getArgument<Member>(0)
            Member(email = m.email, nickname = m.nickname, id = 7L)
        }
        given(oauthAccountRepository.save(any(OAuthAccount::class.java))).willAnswer { it.getArgument<OAuthAccount>(0) }

        val res = service.loginWithOAuth(OAuthLoginReqDto(provider = OAuthProvider.KAKAO, idToken = "token"))

        assertTrue(res.newMember)
        assertNull(res.onboardingCompletedAt)
        assertTrue(res.accessToken.isNotBlank())
        verify(oauthAccountRepository).save(any(OAuthAccount::class.java))
    }

    @Test
    fun `이미 있는 공급자 계정이면 회원을 만들지 않고 newMember가 false이고 온보딩 완료 시각을 내려준다`() {
        val completedAt = Instant.parse("2026-12-01T09:00:00Z")
        given(verifier.verify(OAuthProvider.GOOGLE, "token", null)).willReturn(identity(OAuthProvider.GOOGLE, "g-1"))
        given(
            oauthAccountRepository.findByProviderAndSubject(OAuthProvider.GOOGLE, "g-1"),
        ).willReturn(account(7L, OAuthProvider.GOOGLE, "g-1"))
        given(memberRepository.findById(7L)).willReturn(Optional.of(member(7L, onboardingCompletedAt = completedAt)))

        val res = service.loginWithOAuth(OAuthLoginReqDto(provider = OAuthProvider.GOOGLE, idToken = "token"))

        assertFalse(res.newMember)
        assertEquals(completedAt, res.onboardingCompletedAt)
        verify(memberRepository, never()).save(any(Member::class.java))
    }

    @Test
    fun `이미 가입했지만 온보딩을 마치지 않은 회원이 로그인하면 onboardingCompletedAt이 null이다`() {
        given(verifier.verify(OAuthProvider.GOOGLE, "token", null)).willReturn(identity(OAuthProvider.GOOGLE, "g-2"))
        given(
            oauthAccountRepository.findByProviderAndSubject(OAuthProvider.GOOGLE, "g-2"),
        ).willReturn(account(8L, OAuthProvider.GOOGLE, "g-2"))
        given(memberRepository.findById(8L)).willReturn(Optional.of(member(8L, onboardingCompletedAt = null)))

        val res = service.loginWithOAuth(OAuthLoginReqDto(provider = OAuthProvider.GOOGLE, idToken = "token"))

        assertFalse(res.newMember)
        assertNull(res.onboardingCompletedAt)
    }

    @Test
    fun `로그인하면 refreshToken을 해시로 만료 기간만큼 저장한다`() {
        val res = login(7L)

        assertEquals(7L, refreshTokenStore.tokens[hashToken(res.refreshToken)])
        assertEquals(Duration.ofDays(14), refreshTokenStore.lastTtl)
    }

    @Test
    fun `재발급하면 새 토큰 쌍을 주고 쓴 refreshToken은 다시 쓸 수 없다`() {
        val login = login(7L)

        val reissued = service.reissue(ReissueReqDto(login.refreshToken))

        assertNotEquals(login.refreshToken, reissued.refreshToken)
        assertEquals(7L, refreshTokenStore.tokens[hashToken(reissued.refreshToken)])
        assertUnauthorized { service.reissue(ReissueReqDto(login.refreshToken)) }
    }

    @Test
    fun `저장소에 없는 refreshToken으로 재발급하면 401이다`() {
        assertUnauthorized { service.reissue(ReissueReqDto("unknown")) }
    }

    @Test
    fun `로그아웃하면 그 회원의 refreshToken만 모두 무효가 된다`() {
        val first = login(7L)
        val second = login(7L)
        val other = login(8L)

        service.logout(7L)

        assertUnauthorized { service.reissue(ReissueReqDto(first.refreshToken)) }
        assertUnauthorized { service.reissue(ReissueReqDto(second.refreshToken)) }
        service.reissue(ReissueReqDto(other.refreshToken))
    }

    @Test
    fun `탈퇴하면 그 회원의 refreshToken이 모두 무효가 된다`() {
        val login = login(7L)

        service.withdraw(7L)

        assertUnauthorized { service.reissue(ReissueReqDto(login.refreshToken)) }
        verify(memberRepository).deleteById(7L)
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

    private fun login(memberId: Long): OAuthLoginResDto {
        val subject = "g-$memberId"
        given(verifier.verify(OAuthProvider.GOOGLE, "token-$memberId", null)).willReturn(identity(OAuthProvider.GOOGLE, subject))
        given(
            oauthAccountRepository.findByProviderAndSubject(OAuthProvider.GOOGLE, subject),
        ).willReturn(account(memberId, OAuthProvider.GOOGLE, subject))
        given(memberRepository.findById(memberId)).willReturn(Optional.of(member(memberId)))
        return service.loginWithOAuth(OAuthLoginReqDto(provider = OAuthProvider.GOOGLE, idToken = "token-$memberId"))
    }

    private fun member(
        id: Long,
        onboardingCompletedAt: Instant? = null,
    ) = Member(
        email = "same@example.com",
        nickname = "민지",
        onboardingCompletedAt = onboardingCompletedAt,
        id = id,
    )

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

internal class FakeRefreshTokenStore : RefreshTokenStore {
    val tokens = mutableMapOf<String, Long>()
    var lastTtl: Duration? = null

    override fun save(
        tokenHash: String,
        memberId: Long,
        ttl: Duration,
    ) {
        tokens[tokenHash] = memberId
        lastTtl = ttl
    }

    override fun consume(tokenHash: String): Long? = tokens.remove(tokenHash)

    override fun deleteAllByMemberId(memberId: Long) {
        tokens.values.removeIf { it == memberId }
    }
}
