package com.cklob.momishere.domain.auth

import jakarta.persistence.Column
import jakarta.persistence.Entity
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
    val nickname: String,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
