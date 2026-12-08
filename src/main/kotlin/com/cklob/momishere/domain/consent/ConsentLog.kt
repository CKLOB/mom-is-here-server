package com.cklob.momishere.domain.consent

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 동의·철회 한 번의 이력. 항목별 현재 상태는 이 중 가장 최근 행이다. */
@Entity
@Table(name = "consent_log")
class ConsentLog(
    @Column(nullable = false)
    val memberId: Long,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    val consentType: ConsentType,
    @Column(nullable = false)
    val agreed: Boolean,
    @Column(nullable = false)
    val actedAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
