package com.cklob.momishere.domain.ai.wakeup

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * 내일 일정에 맞춰 깨워줄지 먼저 물은 것 하나 (docs/spec/wake-up-proposal.md).
 * 수락했는지는 여기에 남기지 않는다. 폰에 맡긴 알람의 기록(ai_action)이 답이다.
 */
@Entity
@Table(name = "wake_up_proposal")
class WakeUpProposal(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false)
    val eventId: Long,
    @Column(nullable = false, length = 100)
    val eventTitle: String,
    @Column(nullable = false)
    val eventStartAt: Instant,
    @Column(nullable = false)
    val wakeAt: Instant,
    @Column(nullable = false)
    val createdAt: Instant,
    var declinedAt: Instant? = null,
    /** 통화에서 꺼냈거나 답을 들은 시각. 그 뒤로는 통화에서 먼저 꺼내지 않는다. */
    var quietAt: Instant? = null,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
