package com.cklob.momishere.domain.briefing

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate

interface BriefingItemRepository : JpaRepository<BriefingItem, Long> {
    // 트랜잭션 밖(NOT_SUPPORTED)에서 불려도 조회가 끝나면 커넥션을 돌려준다. 파생 쿼리에는 기본 트랜잭션이 없다.
    @Transactional(readOnly = true)
    fun findAllByMemberIdAndBriefingDate(
        memberId: Long,
        briefingDate: LocalDate,
    ): List<BriefingItem>

    /** 트랜잭션이 끝날 때까지 같은 회원의 브리핑 저장을 줄 세운다. 아직 행이 없어 행 잠금 대신 advisory lock을 쓴다. */
    @Query(value = "SELECT CAST(pg_advisory_xact_lock(hashtextextended('briefing:' || :memberId, 0)) AS text)", nativeQuery = true)
    fun lockByMemberId(memberId: Long): String?
}
