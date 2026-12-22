package com.cklob.momishere.domain.consent

import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate

@Service
@Transactional(readOnly = true)
class ConsentServiceImpl(
    private val consentLogRepository: ConsentLogRepository,
    private val eventPublisher: ApplicationEventPublisher,
    private val transactionTemplate: TransactionTemplate,
) : ConsentService {
    override fun listConsents(memberId: Long): List<ConsentResDto> =
        ConsentType.entries.map { toConsentResDto(it, latestLog(memberId, it)) }

    // 커밋한 뒤 외부 데이터를 지우는 동안 DB 커넥션을 잡지 않는다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun updateConsent(
        memberId: Long,
        consentType: ConsentType,
        agreed: Boolean,
    ): ConsentResDto {
        val log =
            transactionTemplate.execute {
                val saved = consentLogRepository.save(ConsentLog(memberId = memberId, consentType = consentType, agreed = agreed))
                if (!agreed) eventPublisher.publishEvent(ConsentRevokedEvent(memberId, consentType))
                saved
            }
        if (!agreed) eventPublisher.publishEvent(ConsentRevocationCommittedEvent(memberId, consentType))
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
