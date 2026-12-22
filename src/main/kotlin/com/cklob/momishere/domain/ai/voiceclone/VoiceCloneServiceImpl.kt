package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.domain.ai.chat.ChatService
import com.cklob.momishere.domain.ai.voice.AiSpeechClient
import com.cklob.momishere.domain.auth.AuthService
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.auth.MemberWithdrawalStartedEvent
import com.cklob.momishere.domain.auth.MemberWithdrawnEvent
import com.cklob.momishere.domain.connect.ConnectionRepository
import com.cklob.momishere.domain.connect.canonicalPair
import com.cklob.momishere.domain.consent.ConsentRevocationCommittedEvent
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.context.event.EventListener
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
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

    // AI 서비스 호출(최대 60초) 동안 DB 트랜잭션을 잡지 않는다. 동의·중복은 저장할 때 다시 확인한다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun register(reqDto: RegisterVoiceCloneReqDto): VoiceCloneResDto {
        consentService.requireAgreed(reqDto.memberId, ConsentType.VOICE_CLONE)
        requireSelfVoiceConfirmed(reqDto.selfVoiceConfirmed)
        requireAdult(reqDto.birthDate, LocalDate.now(ZoneId.systemDefault()))
        authService.verifyReauthentication(reqDto.memberId, reqDto.reauthProvider, reqDto.reauthIdToken)
        requireNotRegistered(reqDto.memberId)
        val voiceId = aiVoiceCloneClient.createVoice(reqDto.memberId, reqDto.sample)
        return try {
            saveClone(reqDto.memberId, voiceId)
        } catch (e: Throwable) {
            // 커넥션 획득·저장·커밋 어디서 실패하든 방금 만든 공급자 음색을 남기지 않는다.
            deleteProviderVoice(reqDto.memberId, voiceId)
            throw e
        }
    }

    /** 음색을 만드는 동안 동의를 철회했거나 다른 요청이 먼저 등록했으면 던진다. */
    private fun saveClone(
        memberId: Long,
        voiceId: String,
    ): VoiceCloneResDto =
        requireNotNull(
            transactionTemplate.execute {
                voiceCloneRepository.lockByMemberId(memberId)
                consentService.requireAgreed(memberId, ConsentType.VOICE_CLONE)
                requireNotRegistered(memberId)
                voiceCloneRepository.save(VoiceClone(memberId = memberId, providerVoiceId = voiceId)).toResDto()
            },
        )

    private fun requireNotRegistered(memberId: Long) {
        if (voiceCloneRepository.findByMemberId(memberId) != null) {
            throw ExpectedException("이미 등록한 음색이 있습니다. 삭제한 뒤 다시 등록해 주세요.", HttpStatus.CONFLICT)
        }
    }

    override fun get(memberId: Long): VoiceCloneResDto = voiceCloneRepository.findByMemberId(memberId).toResDto()

    // 공급자 음색을 지운 뒤에만 DB 행을 지운다. 공급자 삭제가 실패하면 행이 남아 다시 지울 수 있다. 공급자 삭제는 멱등이다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun delete(memberId: Long) {
        val voiceId = transactionTemplate.execute { findAfterPendingRegistration(memberId)?.providerVoiceId } ?: return
        aiVoiceCloneClient.deleteVoice(memberId, voiceId)
        transactionTemplate.executeWithoutResult {
            // 그사이 다른 요청이 지우고 새로 등록한 음색은 건드리지 않는다.
            findAfterPendingRegistration(memberId)?.takeIf { it.providerVoiceId == voiceId }?.let(voiceCloneRepository::delete)
        }
    }

    /** 저장 중인 등록이 있으면 끝난 뒤에 찾는다. 기다리지 않으면 동의 철회·탈퇴와 겹친 등록이 음색을 남길 수 있다. */
    private fun findAfterPendingRegistration(memberId: Long): VoiceClone? {
        voiceCloneRepository.lockByMemberId(memberId)
        return voiceCloneRepository.findByMemberId(memberId)
    }

    /**
     * 별도 동의를 철회하면 등록한 음색을 지운다. 이후 합성은 기본 음성으로 전환된다.
     * 철회는 이미 커밋됐으므로 삭제가 실패해도 던지지 않는다. 행이 남아 음색 삭제나 철회를 다시 요청하면 지운다.
     */
    @EventListener
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    fun onConsentRevocationCommitted(event: ConsentRevocationCommittedEvent) {
        if (event.consentType != ConsentType.VOICE_CLONE) return
        try {
            delete(event.memberId)
        } catch (e: Exception) {
            log.error("Failed to delete voice after consent revocation. The row is kept for retry memberId={}", event.memberId, e)
        }
    }

    /** 탈퇴하면 DB 행이 함께 지워져(ON DELETE CASCADE) 공급자 음색을 찾을 수 없으므로 먼저 지운다. 실패하면 던져 탈퇴를 막는다. */
    @EventListener
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    fun onMemberWithdrawalStarted(event: MemberWithdrawalStartedEvent) = delete(event.memberId)

    /** 위에서 지운 뒤 회원 행을 지우기 전에 새로 등록한 음색이 있으면 탈퇴를 되돌린다. 잠금은 탈퇴가 커밋될 때까지 등록을 막는다. */
    @EventListener
    @Transactional
    fun onMemberWithdrawn(event: MemberWithdrawnEvent) {
        if (findAfterPendingRegistration(event.memberId) != null) {
            throw ExpectedException("등록한 음색을 지우지 못했습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.SERVICE_UNAVAILABLE)
        }
    }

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

    // ponytail: 저장하지 못한 음색이라 DB 행이 없다. 삭제까지 실패하면 남은 음색은 로그로 찾아 지운다. 잦으면 삭제 대기 테이블과 재시도를 붙인다.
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

    private fun isConnected(
        memberA: Long,
        memberB: Long,
    ): Boolean {
        val (low, high) = canonicalPair(memberA, memberB)
        return connectionRepository.findByMemberLowIdAndMemberHighId(low, high) != null
    }
}

private fun VoiceClone?.toResDto() = VoiceCloneResDto(registered = this != null, createdAt = this?.createdAt)
