package com.cklob.momishere.domain.briefing

import org.springframework.data.jpa.repository.JpaRepository
import java.time.LocalDate

interface BriefingSummaryRepository : JpaRepository<BriefingSummary, Long> {
    fun findByMemberIdAndBriefingDate(
        memberId: Long,
        briefingDate: LocalDate,
    ): BriefingSummary?
}
