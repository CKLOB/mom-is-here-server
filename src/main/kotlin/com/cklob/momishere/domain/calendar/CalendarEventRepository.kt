package com.cklob.momishere.domain.calendar

import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

interface CalendarEventRepository : JpaRepository<CalendarEvent, Long> {
    fun findAllByMemberIdAndStartAtBetween(
        memberId: Long,
        startAtFrom: Instant,
        startAtTo: Instant,
    ): List<CalendarEvent>

    fun findAllByMemberIdAndStartAtGreaterThanEqualAndStartAtLessThanOrderByStartAtAsc(
        memberId: Long,
        startAtFrom: Instant,
        startAtToExclusive: Instant,
    ): List<CalendarEvent>

    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): CalendarEvent?

    fun findByMemberIdAndExternalId(
        memberId: Long,
        externalId: String,
    ): CalendarEvent?

    fun deleteAllByMemberId(memberId: Long)
}
