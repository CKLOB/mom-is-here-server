package com.cklob.momishere.domain.auth.oauth

import com.cklob.momishere.domain.auth.MemberWithdrawnEvent
import org.slf4j.LoggerFactory
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

/**
 * 탈퇴한 회원의 공급자 연결을 끊는다. Apple은 refresh token 철회, 카카오는 연결 끊기다. Google은 앱 쪽 로그아웃으로 충분해 부르지 않는다.
 * 공급자 계정 행은 회원과 함께 지워지므로 이벤트를 받을 때 먼저 읽어 두고, 탈퇴가 커밋된 뒤에 공급자를 부른다.
 */
@Component
class OAuthUnlinkOnWithdrawal(
    private val oauthAccountRepository: OAuthAccountRepository,
    private val appleAuthClient: AppleAuthClient,
    private val appleRefreshTokenCipher: AppleRefreshTokenCipher,
    private val kakaoAuthClient: KakaoAuthClient,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @EventListener
    fun onMemberWithdrawn(event: MemberWithdrawnEvent) {
        val accounts =
            oauthAccountRepository
                .findAllByMemberId(
                    event.memberId,
                ).map { Triple(it.provider, it.subject, it.appleRefreshToken) }
        if (accounts.isEmpty()) return
        val unlink = { accounts.forEach { (provider, subject, appleRefreshToken) -> unlink(provider, subject, appleRefreshToken) } }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                object : TransactionSynchronization {
                    override fun afterCommit() = unlink()
                },
            )
        } else {
            unlink()
        }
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
