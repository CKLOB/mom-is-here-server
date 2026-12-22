package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.domain.ai.chat.ChatService
import com.cklob.momishere.domain.ai.voice.AiSpeechClient
import com.cklob.momishere.domain.auth.AuthService
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.auth.MemberWithdrawnEvent
import com.cklob.momishere.domain.connect.ConnectionRepository
import com.cklob.momishere.domain.connect.canonicalPair
import com.cklob.momishere.domain.consent.ConsentRevokedEvent
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.context.event.EventListener
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Service
@Transactional(readOnly = true)
class VoiceCloneServiceImpl(
    private val voiceCloneRepository: VoiceCloneRepository,
    private val aiVoiceCloneClient: AiVoiceCloneClient,
    private val aiSpeechClient: AiSpeechClient,
    private val consentService: ConsentService,
    private val connectionRepository: ConnectionRepository,
    private val authService: AuthService,
    private val chatService: ChatService,
    private val memberService: MemberService,
    private val voiceCloneSynthesisRepository: VoiceCloneSynthesisRepository,
    private val rateLimit: VoiceCloneRateLimitProperties,
    private val transactionTemplate: TransactionTemplate,
) : VoiceCloneService {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    override fun register(reqDto: RegisterVoiceCloneReqDto): VoiceCloneResDto {
        consentService.requireAgreed(reqDto.memberId, ConsentType.VOICE_CLONE)
        requireSelfVoiceConfirmed(reqDto.selfVoiceConfirmed)
        requireAdult(reqDto.birthDate, LocalDate.now(ZoneId.systemDefault()))
        authService.verifyReauthentication(reqDto.memberId, reqDto.reauthProvider, reqDto.reauthIdToken)
        if (voiceCloneRepository.findByMemberId(reqDto.memberId) != null) {
            throw ExpectedException("이미 등록한 음색이 있습니다. 삭제한 뒤 다시 등록해 주세요.", HttpStatus.CONFLICT)
        }
        val voiceId = aiVoiceCloneClient.createVoice(reqDto.memberId, reqDto.sample)
        deleteProviderVoiceOnRollback(reqDto.memberId, voiceId)
        val clone = voiceCloneRepository.save(VoiceClone(memberId = reqDto.memberId, providerVoiceId = voiceId))
        return clone.toResDto()
    }

    override fun get(memberId: Long): VoiceCloneResDto = voiceCloneRepository.findByMemberId(memberId).toResDto()

    @Transactional
    override fun delete(memberId: Long) {
        val clone = voiceCloneRepository.findByMemberId(memberId) ?: return
        voiceCloneRepository.delete(clone)
        deleteProviderVoice(memberId, clone.providerVoiceId)
    }

    /** 별도 동의를 철회하면 등록한 음색을 지운다. 이후 합성은 기본 음성으로 전환된다. */
    @EventListener
    @Transactional
    fun onConsentRevoked(event: ConsentRevokedEvent) {
        if (event.consentType == ConsentType.VOICE_CLONE) delete(event.memberId)
    }

    /** 탈퇴하면 DB 행(ON DELETE CASCADE)만으로는 공급자 음색이 남으므로 먼저 지운다. */
    @EventListener
    @Transactional
    fun onMemberWithdrawn(event: MemberWithdrawnEvent) = delete(event.memberId)

    // 한도 기록은 자체 트랜잭션으로 커밋한다. 통화는 시작할 때 한 번만 센다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun findCallVoiceId(
        requesterId: Long,
        ownerId: Long,
    ): String? {
        val clone = voiceCloneRepository.findByMemberId(ownerId)
        val source =
            resolveVoiceSource(
                isSelfOrConnected = requesterId == ownerId || isConnected(requesterId, ownerId),
                hasClone = clone != null,
                ownerAgreed = consentService.isAgreed(ownerId, ConsentType.VOICE_CLONE),
            )
        if (source != VoiceSource.CLONED) return null
        recordCloneSynthesis(requesterId, ownerId)
        log.info("Voice call requesterId={} ownerId={}", requesterId, ownerId)
        return clone!!.providerVoiceId
    }

    // AI 서비스 호출(최대 60초) 동안 DB 트랜잭션을 잡지 않는다. 횟수 기록은 recordCloneSynthesis가 먼저 커밋한다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun synthesize(reqDto: SynthesizeClonedSpeechReqDto): SynthesizedSpeechResDto {
        val clone = voiceCloneRepository.findByMemberId(reqDto.ownerId)
        val source =
            resolveVoiceSource(
                isSelfOrConnected = reqDto.requesterId == reqDto.ownerId || isConnected(reqDto.requesterId, reqDto.ownerId),
                hasClone = clone != null,
                ownerAgreed = consentService.isAgreed(reqDto.ownerId, ConsentType.VOICE_CLONE),
            )
        val text = resolveSpeechText(source, reqDto.requesterId, reqDto.text, reqDto.aiMessageId, chatService)
        if (source == VoiceSource.CLONED) recordCloneSynthesis(reqDto.requesterId, reqDto.ownerId)
        // 사칭 의심 시 추적용 감사 로그. 본문은 남기지 않는다.
        log.info(
            "Voice synthesis requesterId={} ownerId={} source={} aiMessageId={} length={}",
            reqDto.requesterId,
            reqDto.ownerId,
            source,
            reqDto.aiMessageId,
            text.length,
        )
        val voiceId = if (source == VoiceSource.CLONED) clone!!.providerVoiceId else null
        val audio = aiSpeechClient.synthesize(reqDto.requesterId, text, voiceId, memberService.findLanguage(reqDto.requesterId))
        return SynthesizedSpeechResDto(audio, source)
    }

    /**
     * 소유자 음색 행을 잠그고 최근 24시간 횟수를 센 뒤 기록을 커밋한다. 같은 음색에 대한 동시 요청은 여기서 줄을 선다.
     * 공급자 합성이 뒤에서 실패해도 기록은 남아 한도에 센다(보수적으로 막는다).
     * ponytail: 요청자 한도는 소유자 행만 잠가서, 한 요청자가 서로 다른 소유자에게 동시에 보내면 연결된 소유자 수만큼 넘을 수 있다. 문제가 되면 요청자 행도 잠근다.
     */
    private fun recordCloneSynthesis(
        requesterId: Long,
        ownerId: Long,
    ) {
        transactionTemplate.executeWithoutResult {
            voiceCloneRepository.findLockedByMemberId(ownerId)
            val since = Instant.now().minus(Duration.ofDays(1))
            requireWithinCloneSynthesisLimit(
                requesterCount = voiceCloneSynthesisRepository.countByRequesterIdAndCreatedAtAfter(requesterId, since),
                ownerCount = voiceCloneSynthesisRepository.countByOwnerIdAndCreatedAtAfter(ownerId, since),
                limits = rateLimit,
            )
            voiceCloneSynthesisRepository.save(VoiceCloneSynthesis(requesterId = requesterId, ownerId = ownerId))
        }
    }

    // ponytail: 공급자 삭제가 실패해도 DB 행은 지워 다시 쓰이지 않게 한다. 남은 음색은 로그로 찾아 지운다. 잦으면 삭제 대기 테이블과 재시도를 붙인다.
    private fun deleteProviderVoice(
        memberId: Long,
        voiceId: String,
    ) {
        try {
            aiVoiceCloneClient.deleteVoice(memberId, voiceId)
        } catch (e: ExpectedException) {
            log.error("Failed to delete AI service voice memberId={} voiceId={}", memberId, voiceId, e)
        }
    }

    /** 동시 등록(UNIQUE 위반) 등으로 저장이 롤백되면 방금 만든 공급자 음색을 지운다. */
    private fun deleteProviderVoiceOnRollback(
        memberId: Long,
        voiceId: String,
    ) {
        TransactionSynchronizationManager.registerSynchronization(
            object : TransactionSynchronization {
                override fun afterCompletion(status: Int) {
                    if (status != TransactionSynchronization.STATUS_COMMITTED) deleteProviderVoice(memberId, voiceId)
                }
            },
        )
    }

    private fun isConnected(
        memberA: Long,
        memberB: Long,
    ): Boolean {
        val (low, high) = canonicalPair(memberA, memberB)
        return connectionRepository.findByMemberLowIdAndMemberHighId(low, high) != null
    }
}

private fun VoiceClone?.toResDto() = VoiceCloneResDto(registered = this != null, createdAt = this?.createdAt)
