package com.cklob.momishere.domain.briefing

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import java.time.LocalDate

interface BriefingItemRepository : JpaRepository<BriefingItem, Long> {
    fun findAllByMemberIdAndBriefingDate(
        memberId: Long,
        briefingDate: LocalDate,
    ): List<BriefingItem>

    /** 트랜잭션이 끝날 때까지 같은 회원의 브리핑 저장·갱신·수락을 줄 세운다. 아직 행이 없어 행 잠금 대신 advisory lock을 쓴다. */
    @Query(value = "SELECT CAST(pg_advisory_xact_lock(hashtextextended('briefing:' || :memberId, 0)) AS text)", nativeQuery = true)
    fun lockByMemberId(memberId: Long): String?
}
