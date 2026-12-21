package com.cklob.momishere.domain.ai.call

import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

interface AiCallRepository : JpaRepository<AiCall, Long> {
    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): AiCall?

    fun findAllByEndedAtIsNullAndStartedAtBefore(startedAt: Instant): List<AiCall>
}
