package com.cklob.momishere.domain.briefing

import org.springframework.data.jpa.repository.JpaRepository
import java.time.LocalDate

interface BriefingItemRepository : JpaRepository<BriefingItem, Long> {
    fun findAllByMemberIdAndBriefingDate(
        memberId: Long,
        briefingDate: LocalDate,
    ): List<BriefingItem>
}
