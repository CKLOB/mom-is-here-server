package com.cklob.momishere.domain.consent

import java.time.Instant

data class UpdateConsentReqDto(
    val agreed: Boolean,
)

data class ConsentResDto(
    val consentType: ConsentType,
    val agreed: Boolean,
    val actedAt: Instant?,
)
