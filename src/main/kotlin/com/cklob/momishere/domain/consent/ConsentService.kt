package com.cklob.momishere.domain.consent

interface ConsentService {
    fun listConsents(memberId: Long): List<ConsentResDto>

    fun updateConsent(
        memberId: Long,
        consentType: ConsentType,
        agreed: Boolean,
    ): ConsentResDto

    fun isAgreed(
        memberId: Long,
        consentType: ConsentType,
    ): Boolean

    /** 동의하지 않았거나 철회한 상태면 던진다. 동의가 필요한 기능의 진입점에서 호출한다. */
    fun requireAgreed(
        memberId: Long,
        consentType: ConsentType,
    )
}
