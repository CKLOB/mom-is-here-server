package com.cklob.momishere.domain.consent

import java.time.Instant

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

    /** 마지막으로 철회한 상태인지. 한 번도 고르지 않았으면 false다. */
    fun hasWithdrawn(
        memberId: Long,
        consentType: ConsentType,
    ): Boolean

    /** 지금 동의한 상태면 마지막으로 동의한 시각, 아니면 null이다. */
    fun agreedAt(
        memberId: Long,
        consentType: ConsentType,
    ): Instant?

    /** 동의하지 않았거나 철회한 상태면 던진다. 동의가 필요한 기능의 진입점에서 호출한다. */
    fun requireAgreed(
        memberId: Long,
        consentType: ConsentType,
    )
}
