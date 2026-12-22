package com.cklob.momishere.domain.checkincall

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate

interface CheckInCallRepository : JpaRepository<CheckInCall, Long> {
    /** 수락·거절·MISSED 전환이 서로의 상태를 덮어쓰지 않게 줄 세운다(SELECT ... FOR UPDATE). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findLockedByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): CheckInCall?

    // 트랜잭션 밖(NOT_SUPPORTED)에서 불려도 조회가 끝나면 커넥션을 돌려준다. 파생 쿼리에는 기본 트랜잭션이 없다.
    @Transactional(readOnly = true)
    fun existsByMemberIdAndScheduledDate(
        memberId: Long,
        scheduledDate: LocalDate,
    ): Boolean

    // 트랜잭션 밖(NOT_SUPPORTED)에서 불려도 조회가 끝나면 커넥션을 돌려준다. 파생 쿼리에는 기본 트랜잭션이 없다.
    @Transactional(readOnly = true)
    fun findTopByMemberIdOrderByScheduledAtDesc(memberId: Long): CheckInCall?

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findLockedByMemberIdAndScheduledDate(
        memberId: Long,
        scheduledDate: LocalDate,
    ): CheckInCall?

    /** 잠금을 기다리는 사이 수락·거절된 행은 Postgres가 조건을 다시 확인해 결과에서 뺀다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findLockedAllByStatusAndScheduledAtLessThanEqual(
        status: CheckInCallStatus,
        cutoff: Instant,
    ): List<CheckInCall>
}
