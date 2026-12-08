package com.cklob.momishere.domain.consent

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus

fun currentlyAgreed(log: ConsentLog?): Boolean = log?.agreed ?: false

fun toConsentResDto(
    consentType: ConsentType,
    log: ConsentLog?,
) = ConsentResDto(
    consentType = consentType,
    agreed = currentlyAgreed(log),
    actedAt = log?.actedAt,
)

/** 다른 기능이 동작 전에 호출한다. 철회했거나 아직 동의하지 않았으면 막는다. */
fun requireAgreedOrThrow(
    agreed: Boolean,
    consentType: ConsentType,
) {
    if (!agreed) {
        throw ExpectedException("${consentType.name} 항목에 동의하지 않아 이용할 수 없습니다.", HttpStatus.FORBIDDEN)
    }
}
