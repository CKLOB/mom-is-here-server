package com.cklob.momishere.domain.consent

import org.springframework.data.jpa.repository.JpaRepository

interface ConsentLogRepository : JpaRepository<ConsentLog, Long> {
    fun findFirstByMemberIdAndConsentTypeOrderByActedAtDescIdDesc(
        memberId: Long,
        consentType: ConsentType,
    ): ConsentLog?
}
