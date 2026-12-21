package com.cklob.momishere.domain.auth.oauth

import org.springframework.data.jpa.repository.JpaRepository

interface OAuthAccountRepository : JpaRepository<OAuthAccount, Long> {
    fun findByProviderAndSubject(
        provider: OAuthProvider,
        subject: String,
    ): OAuthAccount?

    fun findAllByMemberId(memberId: Long): List<OAuthAccount>
}
