package com.cklob.momishere.domain.pattern

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 반복 작업을 완료했다는 기록 하나. activityKey는 호출하는 쪽(집안일 루틴 등)이 정한다. */
@Entity
@Table(name = "activity_completion")
class ActivityCompletion(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false, length = 50)
    val activityKey: String,
    @Column(nullable = false)
    val completedAt: Instant,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
