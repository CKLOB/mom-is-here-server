package com.cklob.momishere.domain.auth

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "member")
class Member(
    @Column(nullable = false, unique = true, length = 255)
    val email: String,
    @Column(nullable = false, length = 100)
    val passwordHash: String,
    @Column(nullable = false, length = 50)
    val nickname: String,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
