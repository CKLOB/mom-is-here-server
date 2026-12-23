package com.cklob.momishere.domain.shopping

import org.springframework.data.jpa.repository.JpaRepository
import java.time.LocalDate

interface OwnedItemRepository : JpaRepository<OwnedItem, Long> {
    fun findAllByMemberId(memberId: Long): List<OwnedItem>

    fun findAllByMemberIdAndExpiresOnBetweenOrderByExpiresOnAscIdAsc(
        memberId: Long,
        from: LocalDate,
        to: LocalDate,
    ): List<OwnedItem>
}
