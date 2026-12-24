package com.cklob.momishere.domain.calendar

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

interface CalendarEventRepository : JpaRepository<CalendarEvent, Long> {
    // 트랜잭션 밖(NOT_SUPPORTED)에서 불려도 조회가 끝나면 커넥션을 돌려준다. 선언한 쿼리에는 기본 트랜잭션이 없다.

    /** 두 시각 사이에 조금이라도 걸친 일정을 이른 순으로 찾는다. 먼저 시작해 이어지는 여러 날 일정도 들어간다. */
    @Transactional(readOnly = true)
    @Query(
        "SELECT e FROM CalendarEvent e WHERE e.memberId = :memberId AND e.source IN :sources " +
            "AND e.startAt < :toExclusive AND (e.startAt >= :from OR e.endAt > :from) ORDER BY e.startAt, e.id",
    )
    fun findOverlapping(
        memberId: Long,
        from: Instant,
        toExclusive: Instant,
        sources: Collection<CalendarEventSource>,
    ): List<CalendarEvent>

    fun findAllByMemberIdAndSourceInAndStartAtGreaterThanEqualAndStartAtLessThanOrderByStartAtAsc(
        memberId: Long,
        sources: Collection<CalendarEventSource>,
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

    fun deleteAllByMemberIdAndSource(
        memberId: Long,
        source: CalendarEventSource,
    )

    /** 모든 회원의 일정 중 곧 시작하는 것. */
    @Query("SELECT e FROM CalendarEvent e WHERE e.startAt > :after AND e.startAt <= :until ORDER BY e.startAt, e.id")
    fun findAllStartingWithin(
        after: Instant,
        until: Instant,
    ): List<CalendarEvent>

    /** 알림을 기록하는 동안 수정·삭제와 다른 실행을 기다리게 한다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM CalendarEvent e WHERE e.id = :id")
    fun lockById(id: Long): CalendarEvent?

    fun findTop50ByMemberIdAndSourceInAndEndAtAfterAndStartAtBeforeOrderByStartAtAsc(
        memberId: Long,
        sources: Collection<CalendarEventSource>,
        endAtAfter: Instant,
        startAtBefore: Instant,
    ): List<CalendarEvent>
}
