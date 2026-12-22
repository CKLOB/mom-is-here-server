package com.cklob.momishere.domain.checkincall

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.time.LocalDate

/** 안부 전화 발신 기록. 하루 1회 초과를 막기 위해 (memberId, scheduledDate)를 유일하게 유지한다. */
@Entity
@Table(name = "check_in_call")
class CheckInCall(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false)
    val scheduledDate: LocalDate,
    @Column(nullable = false)
    val scheduledAt: Instant,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    var status: CheckInCallStatus = CheckInCallStatus.REQUESTED,
    @Column
    var aiCallId: Long? = null,
    @Column
    var respondedAt: Instant? = null,
    @Column(nullable = false)
    val createdAt: Instant = scheduledAt,
    @Column(nullable = false)
    var updatedAt: Instant = scheduledAt,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
) {
    /** 응답 대기 중이거나 MISSED가 된 지 [lateAcceptSeconds]초 안이면 수락할 수 있다. */
    fun canAccept(
        now: Instant,
        lateAcceptSeconds: Long,
    ): Boolean =
        when (status) {
            CheckInCallStatus.REQUESTED -> true
            CheckInCallStatus.MISSED -> respondedAt?.plusSeconds(lateAcceptSeconds)?.isBefore(now) == false
            CheckInCallStatus.ACCEPTED, CheckInCallStatus.DECLINED -> false
        }

    fun accept(
        aiCallId: Long,
        now: Instant = Instant.now(),
    ) {
        this.status = CheckInCallStatus.ACCEPTED
        this.aiCallId = aiCallId
        this.respondedAt = now
        this.updatedAt = now
    }

    fun decline(now: Instant = Instant.now()) {
        this.status = CheckInCallStatus.DECLINED
        this.respondedAt = now
        this.updatedAt = now
    }

    fun markMissed(now: Instant = Instant.now()) {
        if (this.status != CheckInCallStatus.REQUESTED) return
        this.status = CheckInCallStatus.MISSED
        this.respondedAt = now
        this.updatedAt = now
    }
}
