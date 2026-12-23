package com.cklob.momishere.domain.pattern

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 반복 작업을 미뤘다는 기록 하나. 생활 패턴 분석에만 쓰므로 분석을 끄면 남기지 않는다. */
@Entity
@Table(name = "activity_postponement")
class ActivityPostponement(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false, length = 50)
    val activityKey: String,
    @Column(nullable = false)
    val postponedAt: Instant,
    @Column(nullable = false)
    val days: Int,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
