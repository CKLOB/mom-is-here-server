package com.cklob.momishere.domain.shopping

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import java.time.LocalDate

interface OwnedItemRepository : JpaRepository<OwnedItem, Long> {
    fun findAllByMemberId(memberId: Long): List<OwnedItem>

    /** 트랜잭션이 끝날 때까지 같은 회원의 구매 체크와 재료 추가를 줄 세운다. 같은 재료가 두 번 생기지 않게 한다. */
    @Query(value = "SELECT CAST(pg_advisory_xact_lock(hashtextextended('pantry:' || :memberId, 0)) AS text)", nativeQuery = true)
    fun lockByMemberId(memberId: Long): String?

    fun findAllByMemberIdAndExpiresOnBetweenOrderByExpiresOnAscIdAsc(
        memberId: Long,
        from: LocalDate,
        to: LocalDate,
    ): List<OwnedItem>
}
