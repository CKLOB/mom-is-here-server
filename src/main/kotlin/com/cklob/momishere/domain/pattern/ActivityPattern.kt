package com.cklob.momishere.domain.pattern

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 회원·활동별 추정한 반복 주기. memberId + activityKey당 하나다. */
@Entity
@Table(name = "activity_pattern")
class ActivityPattern(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false, length = 50)
    val activityKey: String,
    @Column
    var cycleDays: Int? = null,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    var source: CycleSource = CycleSource.ESTIMATED,
    @Column
    var lastCompletedAt: Instant? = null,
    @Column
    var nextDueAt: Instant? = null,
    @Column(nullable = false)
    var updatedAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
