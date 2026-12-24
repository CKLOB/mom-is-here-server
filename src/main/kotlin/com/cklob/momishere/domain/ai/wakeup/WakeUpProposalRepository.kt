package com.cklob.momishere.domain.ai.wakeup

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

interface WakeUpProposalRepository : JpaRepository<WakeUpProposal, Long> {
    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): WakeUpProposal?

    fun findFirstByMemberIdOrderByIdDesc(memberId: Long): WakeUpProposal?

    @Transactional
    @Modifying
    @Query("DELETE FROM WakeUpProposal p WHERE p.wakeAt < :before")
    fun deleteAllByWakeAtBefore(before: Instant): Int
}
