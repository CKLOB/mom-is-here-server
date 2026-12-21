package com.cklob.momishere.domain.consent

import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class ConsentServiceImpl(
    private val consentLogRepository: ConsentLogRepository,
    private val eventPublisher: ApplicationEventPublisher,
) : ConsentService {
    override fun listConsents(memberId: Long): List<ConsentResDto> =
        ConsentType.entries.map { toConsentResDto(it, latestLog(memberId, it)) }

    @Transactional
    override fun updateConsent(
        memberId: Long,
        consentType: ConsentType,
        agreed: Boolean,
    ): ConsentResDto {
        val log = consentLogRepository.save(ConsentLog(memberId = memberId, consentType = consentType, agreed = agreed))
        if (!agreed) eventPublisher.publishEvent(ConsentRevokedEvent(memberId, consentType))
        return toConsentResDto(consentType, log)
    }

    override fun isAgreed(
        memberId: Long,
        consentType: ConsentType,
    ): Boolean = currentlyAgreed(latestLog(memberId, consentType))

    override fun requireAgreed(
        memberId: Long,
        consentType: ConsentType,
    ) = requireAgreedOrThrow(isAgreed(memberId, consentType), consentType)

    private fun latestLog(
        memberId: Long,
        consentType: ConsentType,
    ) = consentLogRepository.findFirstByMemberIdAndConsentTypeOrderByActedAtDescIdDesc(memberId, consentType)
}
