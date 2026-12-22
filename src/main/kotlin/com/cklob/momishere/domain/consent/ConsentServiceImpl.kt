package com.cklob.momishere.domain.consent

import com.cklob.momishere.domain.ai.voiceclone.VoiceDeletion
import com.cklob.momishere.domain.ai.voiceclone.VoiceDeletionWorker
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
    private val voiceDeletionWorker: VoiceDeletionWorker,
    private val transactionTemplate: TransactionTemplate,
) : ConsentService {
    override fun listConsents(memberId: Long): List<ConsentResDto> =
        ConsentType.entries.map { toConsentResDto(it, latestLog(memberId, it)) }

    // 음색 동의를 철회하면 등록한 음색도 같은 트랜잭션에서 지운다. 공급자 삭제는 커밋한 뒤 DB 커넥션 없이 한다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun updateConsent(
        memberId: Long,
        consentType: ConsentType,
        agreed: Boolean,
    ): ConsentResDto {
        var voiceDeletion: VoiceDeletion? = null
        val log =
            transactionTemplate.execute {
                val saved = consentLogRepository.save(ConsentLog(memberId = memberId, consentType = consentType, agreed = agreed))
                if (!agreed) eventPublisher.publishEvent(ConsentRevokedEvent(memberId, consentType))
                if (!agreed && consentType == ConsentType.VOICE_CLONE) voiceDeletion = voiceDeletionWorker.enqueue(memberId)
                saved
            }
        voiceDeletion?.let(voiceDeletionWorker::attempt)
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
