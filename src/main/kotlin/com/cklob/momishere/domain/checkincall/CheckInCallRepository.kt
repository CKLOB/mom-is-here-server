package com.cklob.momishere.domain.checkincall

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate

interface CheckInCallRepository : JpaRepository<CheckInCall, Long> {
    fun findByIdAndMemberId(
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

    fun findAllByStatusAndScheduledAtLessThanEqual(
        status: CheckInCallStatus,
        cutoff: Instant,
    ): List<CheckInCall>
}
