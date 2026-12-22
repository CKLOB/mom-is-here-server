package com.cklob.momishere.domain.auth

import com.cklob.momishere.domain.ai.voiceclone.VoiceDeletion
import com.cklob.momishere.domain.ai.voiceclone.VoiceDeletionWorker
import com.cklob.momishere.domain.auth.oauth.AppleAuthClient
import com.cklob.momishere.domain.auth.oauth.AppleProperties
import com.cklob.momishere.domain.auth.oauth.AppleRefreshTokenCipher
import com.cklob.momishere.domain.auth.oauth.KakaoAuthClient
import com.cklob.momishere.domain.auth.oauth.OAuthAccount
import com.cklob.momishere.domain.auth.oauth.OAuthAccountRepository
import com.cklob.momishere.domain.auth.oauth.OAuthIdTokenVerifier
import com.cklob.momishere.domain.auth.oauth.OAuthIdentity
import com.cklob.momishere.domain.auth.oauth.OAuthProperties
import com.cklob.momishere.domain.auth.oauth.OAuthProvider
import com.cklob.momishere.domain.auth.oauth.OAuthUnlinkOnWithdrawal
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.currentTxState
import com.cklob.momishere.global.security.JwtProperties
import com.cklob.momishere.global.security.JwtProvider
import com.cklob.momishere.global.transactionalProxy
import org.mockito.Mockito.mock
import org.springframework.context.ApplicationEventPublisher
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** 로그인·재인증·탈퇴: 외부 호출은 트랜잭션 밖, 저장은 쓰기 트랜잭션. */
class AuthTransactionTest {
    private val calls = mutableListOf<Pair<String, TxState>>()
    private var account: OAuthAccount? = null
    private var onSaveAccount: () -> Unit = {}
    private var onEvent: (Any) -> Unit = {}

    private fun record(name: String) {
        calls += name to currentTxState()
    }

    private val memberRepository =
        mock(MemberRepository::class.java) {
            record("member.${it.method.name}")
            if (it.method.name == "save") Member(email = null, nickname = "민지", id = 7L) else null
        }
    private val accountRepository =
        mock(OAuthAccountRepository::class.java) {
            record("account.${it.method.name}")
            when (it.method.name) {
                "findByProviderAndSubject" -> account
                "findAllByMemberId" -> listOfNotNull(account)
                "save" -> {
                    onSaveAccount()
                    it.getArgument<Any>(0)
                }
                else -> null
            }
        }
    private val verifier =
        mock(OAuthIdTokenVerifier::class.java) {
            record("verify")
            OAuthIdentity(OAuthProvider.APPLE, "a-1", email = null, name = null, issuedAt = Instant.now())
        }
    private val appleAuthClient =
        mock(AppleAuthClient::class.java) {
            record(it.method.name)
            if (it.method.name == "exchangeCode") "apple-token" else true
        }
    private val properties =
        OAuthProperties(apple = AppleProperties(refreshTokenKey = Base64.getEncoder().encodeToString(ByteArray(32) { 1 })))
    private val cipher = AppleRefreshTokenCipher(properties)
    private val jwtProperties = JwtProperties("test-secret-key-for-jwt-provider-unit-test-only-32bytes", 30, 14)
    private val transactionManager = InMemoryTransactionManager()
    private val service =
        transactionalProxy<AuthService>(
            AuthServiceImpl(
                memberRepository = memberRepository,
                refreshTokenStore = FakeRefreshTokenStore(),
                oauthAccountRepository = accountRepository,
                oauthIdTokenVerifier = verifier,
                oauthProperties = properties,
                appleAuthClient = appleAuthClient,
                appleRefreshTokenCipher = cipher,
                jwtProvider = JwtProvider(jwtProperties),
                jwtProperties = jwtProperties,
                eventPublisher =
                    ApplicationEventPublisher {
                        record(it.javaClass.simpleName)
                        onEvent(it)
                    },
                oauthUnlinkOnWithdrawal =
                    OAuthUnlinkOnWithdrawal(accountRepository, appleAuthClient, cipher, mock(KakaoAuthClient::class.java)),
                voiceDeletionWorker =
                    mock(VoiceDeletionWorker::class.java) {
                        record("voice.${it.method.name}")
                        if (it.method.name == "enqueue") VoiceDeletion(providerVoiceId = "v") else null
                    },
                transactionTemplate = TransactionTemplate(transactionManager),
            ),
            transactionManager,
        )
    private val reqDto = OAuthLoginReqDto(provider = OAuthProvider.APPLE, idToken = "token", authorizationCode = "code")

    @Test
    fun `토큰 검증과 Apple 코드 교환은 트랜잭션 밖에서 먼저 하고 가입만 쓰기 트랜잭션에서 한다`() {
        service.loginWithOAuth(reqDto)

        assertEquals(
            listOf(
                "verify" to TxState.NONE,
                "exchangeCode" to TxState.NONE,
                "account.findByProviderAndSubject" to TxState.WRITABLE,
                "member.save" to TxState.WRITABLE,
                "account.save" to TxState.WRITABLE,
            ),
            calls,
        )
    }

    @Test
    fun `첫 로그인이 겹쳐 가입에 지면 예외는 그대로 던지고 Apple 토큰은 이긴 쪽 계정에 남긴다`() {
        val winner = OAuthAccount(memberId = 8L, provider = OAuthProvider.APPLE, subject = "a-1")
        onSaveAccount = {
            account = winner
            throw DataIntegrityViolationException("uq_oauth_account_provider_subject")
        }

        assertFailsWith<DataIntegrityViolationException> { service.loginWithOAuth(reqDto) }

        assertEquals("account.findByProviderAndSubject" to TxState.WRITABLE, calls.last())
        assertEquals("apple-token", cipher.decrypt(requireNotNull(winner.appleRefreshToken)))
    }

    @Test
    fun `재인증은 트랜잭션 밖에서 공개키로 토큰을 검증한다`() {
        account = OAuthAccount(memberId = 7L, provider = OAuthProvider.APPLE, subject = "a-1")

        service.verifyReauthentication(7L, OAuthProvider.APPLE, "token")

        assertEquals("verify" to TxState.NONE, calls.first())
    }

    @Test
    fun `탈퇴는 음색 삭제 대기를 회원 삭제와 함께 저장하고 외부 호출은 커밋 뒤 트랜잭션 밖에서 한다`() {
        givenLinkedAccount()

        service.withdraw(7L)

        assertEquals(
            listOf(
                "account.findAllByMemberId" to TxState.WRITABLE,
                "voice.enqueue" to TxState.WRITABLE,
                "MemberWithdrawnEvent" to TxState.WRITABLE,
                "member.deleteById" to TxState.WRITABLE,
                "revoke" to TxState.NONE,
                "voice.attempt" to TxState.NONE,
            ),
            calls,
        )
    }

    @Test
    fun `탈퇴 트랜잭션이 실패하면 공급자 연결을 끊지도 음색을 지우지도 않는다`() {
        givenLinkedAccount()
        onEvent = { throw IllegalStateException("실패") }

        assertFailsWith<IllegalStateException> { service.withdraw(7L) }

        assertEquals(emptyList(), calls.filter { it.first in setOf("member.deleteById", "revoke", "voice.attempt") })
    }

    private fun givenLinkedAccount() {
        account =
            OAuthAccount(memberId = 7L, provider = OAuthProvider.APPLE, subject = "a-1", appleRefreshToken = cipher.encrypt("apple-token"))
    }
}
