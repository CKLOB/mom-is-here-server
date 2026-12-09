package com.cklob.momishere.domain.auth

import com.cklob.momishere.domain.auth.oauth.AppleAuthClient
import com.cklob.momishere.domain.auth.oauth.AppleRefreshTokenCipher
import com.cklob.momishere.domain.auth.oauth.OAuthAccount
import com.cklob.momishere.domain.auth.oauth.OAuthAccountRepository
import com.cklob.momishere.domain.auth.oauth.OAuthIdTokenVerifier
import com.cklob.momishere.domain.auth.oauth.OAuthIdentity
import com.cklob.momishere.domain.auth.oauth.OAuthProperties
import com.cklob.momishere.domain.auth.oauth.OAuthProvider
import com.cklob.momishere.domain.auth.oauth.isFreshlyIssued
import com.cklob.momishere.domain.auth.oauth.resolveNickname
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.security.JwtProperties
import com.cklob.momishere.global.security.JwtProvider
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
@Transactional(readOnly = true)
class AuthServiceImpl(
    private val memberRepository: MemberRepository,
    private val refreshTokenRepository: RefreshTokenRepository,
    private val oauthAccountRepository: OAuthAccountRepository,
    private val oauthIdTokenVerifier: OAuthIdTokenVerifier,
    private val oauthProperties: OAuthProperties,
    private val appleAuthClient: AppleAuthClient,
    private val appleRefreshTokenCipher: AppleRefreshTokenCipher,
    private val jwtProvider: JwtProvider,
    private val jwtProperties: JwtProperties,
    private val eventPublisher: ApplicationEventPublisher,
) : AuthService {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    override fun loginWithOAuth(reqDto: OAuthLoginReqDto): OAuthLoginResDto {
        val identity = oauthIdTokenVerifier.verify(reqDto.provider, reqDto.idToken, reqDto.nonce)
        // ponytail: 같은 계정으로 동시에 처음 로그인하면 UNIQUE 위반으로 한쪽이 500이 된다. 앱이 다시 시도하면 로그인된다.
        val existing = oauthAccountRepository.findByProviderAndSubject(identity.provider, identity.subject)
        val account = existing ?: signUp(identity, reqDto.nickname)
        if (identity.provider == OAuthProvider.APPLE && !reqDto.authorizationCode.isNullOrBlank()) {
            storeAppleRefreshToken(account, reqDto.authorizationCode)
        }
        val tokens = issueTokens(account.memberId)
        return OAuthLoginResDto(
            accessToken = tokens.accessToken,
            refreshToken = tokens.refreshToken,
            newMember = existing == null,
        )
    }

    @Transactional
    override fun reissue(reqDto: ReissueReqDto): TokenResDto {
        val tokenHash = hashToken(reqDto.refreshToken)
        val refreshToken =
            refreshTokenRepository.findByTokenHash(tokenHash)
                ?: throw ExpectedException("유효하지 않은 refreshToken입니다.", HttpStatus.UNAUTHORIZED)
        refreshTokenRepository.delete(refreshToken)
        if (isExpired(refreshToken.expiresAt)) {
            throw ExpectedException("만료된 refreshToken입니다.", HttpStatus.UNAUTHORIZED)
        }
        return issueTokens(refreshToken.memberId)
    }

    @Transactional
    override fun logout(memberId: Long) {
        refreshTokenRepository.deleteByMemberId(memberId)
    }

    @Transactional
    override fun withdraw(memberId: Long) {
        eventPublisher.publishEvent(MemberWithdrawnEvent(memberId))
        memberRepository.deleteById(memberId)
    }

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

    private fun storeAppleRefreshToken(
        account: OAuthAccount,
        authorizationCode: String,
    ) {
        if (!appleRefreshTokenCipher.configured) {
            log.warn("Apple refresh token key is not set. Skipping refresh token storage")
            return
        }
        appleAuthClient
            .exchangeCode(authorizationCode)
            ?.let(appleRefreshTokenCipher::encrypt)
            ?.let { account.appleRefreshToken = it }
    }

    private fun signUp(
        identity: OAuthIdentity,
        requestedNickname: String?,
    ): OAuthAccount {
        val member =
            memberRepository.save(
                Member(
                    email = identity.email?.take(255),
                    nickname = resolveNickname(requestedNickname, identity.name),
                ),
            )
        return oauthAccountRepository.save(
            OAuthAccount(
                memberId = requireNotNull(member.id),
                provider = identity.provider,
                subject = identity.subject,
            ),
        )
    }

    private fun issueTokens(memberId: Long): TokenResDto {
        val accessToken = jwtProvider.createAccessToken(memberId)
        val refreshTokenValue = generateRefreshTokenValue()
        refreshTokenRepository.save(
            RefreshToken(
                memberId = memberId,
                tokenHash = hashToken(refreshTokenValue),
                expiresAt = Instant.now().plusSeconds(jwtProperties.refreshTokenExpirationDays * 24 * 60 * 60),
            ),
        )
        return TokenResDto(accessToken = accessToken, refreshToken = refreshTokenValue)
    }
}
