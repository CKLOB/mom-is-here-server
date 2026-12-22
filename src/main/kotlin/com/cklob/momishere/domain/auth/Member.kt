package com.cklob.momishere.domain.auth

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 회원. 로그인은 공급자 계정(OAuthAccount)으로만 한다. */
@Entity
@Table(name = "member")
class Member(
    /** 공급자가 알려 준 이메일. 없을 수 있고 회원 식별에 쓰지 않는다. */
    @Column(length = 255)
    val email: String?,
    @Column(nullable = false, length = 50)
    var nickname: String,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    var language: MemberLanguage = MemberLanguage.KO,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Column
    var onboardingCompletedAt: Instant? = null,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
) {
    /** 온보딩을 완료 처리한다. 이미 완료됐으면 기존 완료 시각을 유지한다. */
    fun completeOnboarding(completedAt: Instant = Instant.now()): Instant {
        val existing = onboardingCompletedAt
        if (existing != null) return existing
        onboardingCompletedAt = completedAt
        return completedAt
    }
}
