package com.cklob.momishere.domain.calendar

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

interface CalendarEventRepository : JpaRepository<CalendarEvent, Long> {
    // 트랜잭션 밖(NOT_SUPPORTED)에서 불려도 조회가 끝나면 커넥션을 돌려준다. 파생 쿼리에는 기본 트랜잭션이 없다.
    @Transactional(readOnly = true)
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

    @Query("SELECT e.startAt FROM CalendarEvent e WHERE e.memberId = :memberId AND e.startAt >= :from AND e.startAt < :toExclusive")
    fun findStartTimes(
        memberId: Long,
        from: Instant,
        toExclusive: Instant,
    ): List<Instant>

    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): CalendarEvent?

    fun findByMemberIdAndExternalId(
        memberId: Long,
        externalId: String,
    ): CalendarEvent?

    fun deleteAllByMemberId(memberId: Long)

    fun findTop50ByMemberIdAndEndAtAfterAndStartAtBeforeOrderByStartAtAsc(
        memberId: Long,
        endAtAfter: Instant,
        startAtBefore: Instant,
    ): List<CalendarEvent>
}
