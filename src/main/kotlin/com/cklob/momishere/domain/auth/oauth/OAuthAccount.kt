package com.cklob.momishere.domain.auth.oauth

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 회원이 로그인한 공급자 계정. (provider, subject)는 회원 하나에만 연결된다. */
@Entity
@Table(name = "oauth_account")
class OAuthAccount(
    @Column(nullable = false)
    val memberId: Long,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    val provider: OAuthProvider,
    /** 공급자 ID 토큰의 sub */
    @Column(nullable = false, length = 255)
    val subject: String,
    /** Apple만. AppleRefreshTokenCipher로 암호화한 값이다. 탈퇴할 때 Apple 연결을 철회하는 데 쓴다. */
    @Column(length = 1000)
    var appleRefreshToken: String? = null,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
