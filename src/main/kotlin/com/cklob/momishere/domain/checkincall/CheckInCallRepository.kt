package com.cklob.momishere.domain.checkincall

import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant
import java.time.LocalDate

interface CheckInCallRepository : JpaRepository<CheckInCall, Long> {
    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): CheckInCall?

    fun existsByMemberIdAndScheduledDate(
        memberId: Long,
        scheduledDate: LocalDate,
    ): Boolean

    fun findTopByMemberIdOrderByScheduledAtDesc(memberId: Long): CheckInCall?

    fun findAllByStatusAndScheduledAtLessThanEqual(
        status: CheckInCallStatus,
        cutoff: Instant,
    ): List<CheckInCall>
}
