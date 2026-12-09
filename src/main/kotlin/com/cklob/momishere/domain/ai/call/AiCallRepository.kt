package com.cklob.momishere.domain.ai.call

import org.springframework.data.jpa.repository.JpaRepository

interface AiCallRepository : JpaRepository<AiCall, Long> {
    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): AiCall?
}
