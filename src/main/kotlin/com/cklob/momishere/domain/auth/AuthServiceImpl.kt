package com.cklob.momishere.domain.auth

import com.cklob.momishere.domain.ai.voiceclone.VoiceDeletion
import com.cklob.momishere.domain.ai.voiceclone.VoiceDeletionWorker
import com.cklob.momishere.domain.auth.oauth.AppleAuthClient
import com.cklob.momishere.domain.auth.oauth.AppleRefreshTokenCipher
import com.cklob.momishere.domain.auth.oauth.OAuthAccount
import com.cklob.momishere.domain.auth.oauth.OAuthAccountRepository
import com.cklob.momishere.domain.auth.oauth.OAuthIdTokenVerifier
import com.cklob.momishere.domain.auth.oauth.OAuthIdentity
import com.cklob.momishere.domain.auth.oauth.OAuthProperties
import com.cklob.momishere.domain.auth.oauth.OAuthProvider
import com.cklob.momishere.domain.auth.oauth.OAuthUnlinkOnWithdrawal
import com.cklob.momishere.domain.auth.oauth.isFreshlyIssued
import com.cklob.momishere.domain.auth.oauth.resolveNickname
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.security.JwtProperties
import com.cklob.momishere.global.security.JwtProvider
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationEventPublisher
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration

@Service
@Transactional(readOnly = true)
class AuthServiceImpl(
    private val memberRepository: MemberRepository,
    private val refreshTokenStore: RefreshTokenStore,
    private val oauthAccountRepository: OAuthAccountRepository,
    private val oauthIdTokenVerifier: OAuthIdTokenVerifier,
    private val oauthProperties: OAuthProperties,
    private val appleAuthClient: AppleAuthClient,
    private val appleRefreshTokenCipher: AppleRefreshTokenCipher,
    private val jwtProvider: JwtProvider,
    private val jwtProperties: JwtProperties,
    private val eventPublisher: ApplicationEventPublisher,
    private val oauthUnlinkOnWithdrawal: OAuthUnlinkOnWithdrawal,
    private val voiceDeletionWorker: VoiceDeletionWorker,
    private val transactionTemplate: TransactionTemplate,
) : AuthService {
    private val log = LoggerFactory.getLogger(javaClass)

    // 공개키 조회와 Apple 코드 교환(각 최대 10초) 동안 DB 커넥션을 잡지 않는다. 가입과 토큰 저장만 트랜잭션으로 묶는다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun loginWithOAuth(reqDto: OAuthLoginReqDto): OAuthLoginResDto {
        val identity = oauthIdTokenVerifier.verify(reqDto.provider, reqDto.idToken, reqDto.nonce)
        val appleRefreshToken =
            reqDto.authorizationCode
                ?.takeIf { identity.provider == OAuthProvider.APPLE && it.isNotBlank() }
                ?.let(::exchangeAppleRefreshToken)
        return try {
            requireNotNull(transactionTemplate.execute { saveLogin(identity, reqDto.nickname, appleRefreshToken) })
        } catch (e: DataIntegrityViolationException) {
            keepAppleRefreshToken(identity, appleRefreshToken)
            throw e
        }
    }

    private fun saveLogin(
        identity: OAuthIdentity,
        nickname: String?,
        appleRefreshToken: String?,
    ): OAuthLoginResDto {
        // ponytail: 같은 계정으로 동시에 처음 로그인하면 UNIQUE 위반으로 한쪽이 500이 된다. 앱이 다시 시도하면 로그인된다.
        val existing = oauthAccountRepository.findByProviderAndSubject(identity.provider, identity.subject)
        val (account, member) =
            if (existing != null) {
                val existingMember =
                    memberRepository.findById(existing.memberId).orElseThrow {
                        ExpectedException("회원을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
                    }
                existing to existingMember
            } else {
                signUp(identity, nickname)
            }
        appleRefreshToken?.let { account.appleRefreshToken = it }
        val tokens = issueTokens(account.memberId)
        return OAuthLoginResDto(
            accessToken = tokens.accessToken,
            refreshToken = tokens.refreshToken,
            newMember = existing == null,
            onboardingCompletedAt = member.onboardingCompletedAt,
        )
    }

    // 재발급·로그아웃은 Redis만 쓴다. DB 커넥션을 잡지 않는다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun reissue(reqDto: ReissueReqDto): TokenResDto {
        val memberId =
            refreshTokenStore.consume(hashToken(reqDto.refreshToken))
                ?: throw ExpectedException("유효하지 않은 refreshToken입니다.", HttpStatus.UNAUTHORIZED)
        return issueTokens(memberId)
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun logout(memberId: Long) {
        refreshTokenStore.deleteAllByMemberId(memberId)
    }

    // 외부 호출(공급자 연결 끊기, 음색 삭제)은 커밋한 뒤 트랜잭션 밖에서 한다. 실패해도 탈퇴는 끝난 것이다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun withdraw(memberId: Long) {
        var voiceDeletion: VoiceDeletion? = null
        val unlink =
            transactionTemplate.execute {
                // 공급자 계정 행은 회원과 함께 지워지므로 먼저 읽어 둔다.
                val unlink = oauthUnlinkOnWithdrawal.prepare(memberId)
                // 음색 행도 회원과 함께 지워지므로(ON DELETE CASCADE) 공급자에서 지울 음색을 먼저 남긴다.
                voiceDeletion = voiceDeletionWorker.enqueue(memberId)
                eventPublisher.publishEvent(MemberWithdrawnEvent(memberId))
                memberRepository.deleteById(memberId)
                // 트랜잭션 안에서 지운다. Redis가 실패하면 탈퇴가 롤백되고, 다시 요청하면 된다.
                refreshTokenStore.deleteAllByMemberId(memberId)
                unlink
            }
        // 연결 끊기는 재시도가 없고 음색 삭제는 있으므로 연결 끊기를 먼저 한다.
        unlink?.invoke()
        voiceDeletion?.let(voiceDeletionWorker::attempt)
    }

    // 공개키 조회 동안 DB 커넥션을 잡지 않는다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun verifyReauthentication(
        memberId: Long,
        provider: OAuthProvider,
        idToken: String,
    ) {
        val identity = oauthIdTokenVerifier.verify(provider, idToken)
        val account = oauthAccountRepository.findByProviderAndSubject(identity.provider, identity.subject)
        if (account?.memberId != memberId) {
            throw ExpectedException("가입한 계정으로 다시 로그인해 주세요.", HttpStatus.UNAUTHORIZED)
        }
        if (!isFreshlyIssued(identity.issuedAt, oauthProperties.reauthMaxAge)) {
            throw ExpectedException("본인 확인 시간이 지났습니다. 다시 로그인해 주세요.", HttpStatus.UNAUTHORIZED)
        }
    }

    /** 암호화한 refresh token을 돌려준다. 키가 없거나 교환에 실패하면 null이고 로그인은 계속한다. */
    private fun exchangeAppleRefreshToken(authorizationCode: String): String? {
        if (!appleRefreshTokenCipher.configured) {
            log.warn("Apple refresh token key is not set. Skipping refresh token storage")
            return null
        }
        return appleAuthClient.exchangeCode(authorizationCode)?.let(appleRefreshTokenCipher::encrypt)
    }

    /** 첫 로그인이 겹쳐 가입에 졌어도, 한 번만 쓸 수 있는 코드로 받은 토큰은 이긴 쪽 계정에 남긴다. 없으면 탈퇴할 때 Apple 연결을 철회하지 못한다. */
    private fun keepAppleRefreshToken(
        identity: OAuthIdentity,
        appleRefreshToken: String?,
    ) {
        if (appleRefreshToken == null) return
        transactionTemplate.executeWithoutResult {
            oauthAccountRepository.findByProviderAndSubject(identity.provider, identity.subject)?.appleRefreshToken = appleRefreshToken
        }
    }

    private fun signUp(
        identity: OAuthIdentity,
        requestedNickname: String?,
    ): Pair<OAuthAccount, Member> {
        val member =
            memberRepository.save(
                Member(
                    email = identity.email?.take(255),
                    nickname = resolveNickname(requestedNickname, identity.name),
                ),
            )
        val account =
            oauthAccountRepository.save(
                OAuthAccount(
                    memberId = requireNotNull(member.id),
                    provider = identity.provider,
                    subject = identity.subject,
                ),
            )
        return account to member
    }

    private fun issueTokens(memberId: Long): TokenResDto {
        val accessToken = jwtProvider.createAccessToken(memberId)
        val refreshTokenValue = generateRefreshTokenValue()
        refreshTokenStore.save(
            tokenHash = hashToken(refreshTokenValue),
            memberId = memberId,
            ttl = Duration.ofDays(jwtProperties.refreshTokenExpirationDays),
        )
        return TokenResDto(accessToken = accessToken, refreshToken = refreshTokenValue)
    }
}
