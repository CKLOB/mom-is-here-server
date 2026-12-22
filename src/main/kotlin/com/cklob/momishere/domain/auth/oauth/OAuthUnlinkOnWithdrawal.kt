package com.cklob.momishere.domain.auth.oauth

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * 탈퇴한 회원의 공급자 연결을 끊는다. Apple은 refresh token 철회, 카카오는 연결 끊기다. Google은 앱 쪽 로그아웃으로 충분해 부르지 않는다.
 * 공급자 계정 행은 회원과 함께 지워지므로 지우기 전에 읽어 두고, 탈퇴가 커밋된 뒤에 공급자를 부른다.
 */
@Component
class OAuthUnlinkOnWithdrawal(
    private val oauthAccountRepository: OAuthAccountRepository,
    private val appleAuthClient: AppleAuthClient,
    private val appleRefreshTokenCipher: AppleRefreshTokenCipher,
    private val kakaoAuthClient: KakaoAuthClient,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** 탈퇴 트랜잭션 안에서 부른다. 돌려준 함수는 커밋한 뒤 트랜잭션 밖에서 부른다. afterCommit 콜백에서는 커넥션이 아직 반환되지 않는다. */
    fun prepare(memberId: Long): () -> Unit {
        val accounts = oauthAccountRepository.findAllByMemberId(memberId).map { Triple(it.provider, it.subject, it.appleRefreshToken) }
        return { accounts.forEach { (provider, subject, appleRefreshToken) -> unlink(provider, subject, appleRefreshToken) } }
    }

    // ponytail: 실패하면 로그만 남긴다. 잦으면 철회 대기 테이블과 재시도를 붙인다.
    private fun unlink(
        provider: OAuthProvider,
        subject: String,
        appleRefreshToken: String?,
    ) {
        when (provider) {
            OAuthProvider.APPLE ->
                when (val refreshToken = appleRefreshToken?.let(appleRefreshTokenCipher::decrypt)) {
                    null -> log.warn("No usable Apple refresh token to revoke subject={}", subject)
                    else -> appleAuthClient.revoke(refreshToken)
                }
            OAuthProvider.KAKAO -> kakaoAuthClient.unlink(subject)
            OAuthProvider.GOOGLE -> Unit
        }
    }
}
