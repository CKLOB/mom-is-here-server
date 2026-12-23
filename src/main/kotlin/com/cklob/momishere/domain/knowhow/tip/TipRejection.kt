package com.cklob.momishere.domain.knowhow.tip

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** AI가 회원의 팁을 거절했거나, 회원이 운영자를 기다리던 팁을 지운 기록. 팁을 지워도 남는다. 탈퇴하면 ON DELETE CASCADE로 지워진다. */
@Entity
@Table(name = "tip_rejection")
class TipRejection(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
