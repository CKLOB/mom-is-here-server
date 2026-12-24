package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.domain.ai.chat.ChatService
import com.cklob.momishere.domain.ai.clone.CloneService
import com.cklob.momishere.domain.ai.voice.AiSpeechClient
import com.cklob.momishere.domain.auth.AuthService
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.connect.ConnectionRepository
import com.cklob.momishere.domain.connect.canonicalPair
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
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
    private val cloneService: CloneService,
    private val connectionRepository: ConnectionRepository,
    private val authService: AuthService,
    private val chatService: ChatService,
    private val memberService: MemberService,
    private val voiceCloneSynthesisRepository: VoiceCloneSynthesisRepository,
    private val rateLimit: VoiceCloneRateLimitProperties,
    private val transactionTemplate: TransactionTemplate,
    private val voiceDeletionRepository: VoiceDeletionRepository,
    private val voiceDeletionWorker: VoiceDeletionWorker,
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
            discardUnsavedVoice(reqDto.memberId, voiceId)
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

    // 공급자 삭제가 실패해도 음색은 바로 쓸 수 없고, 남은 공급자 음색은 VoiceDeletionWorker가 다시 지운다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun delete(memberId: Long) {
        transactionTemplate.execute { voiceDeletionWorker.enqueue(memberId) }?.let(voiceDeletionWorker::attempt)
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
                ownerAgreed = isVoiceAllowed(requesterId, ownerId),
            )
        if (source != VoiceSource.CLONED) return null
        recordCloneSynthesis(requesterId, ownerId)
        log.info("Voice call requesterId={} ownerId={}", requesterId, ownerId)
        return clone!!.providerVoiceId
    }

    override fun findUsage(
        requesterId: Long,
        ownerId: Long,
    ): VoiceCloneUsageResDto {
        val clone = voiceCloneRepository.findByMemberId(ownerId)
        val source =
            resolveVoiceSource(
                isSelfOrConnected = requesterId == ownerId || isConnected(requesterId, ownerId),
                hasClone = clone != null,
                ownerAgreed = isVoiceAllowed(requesterId, ownerId),
            )
        val usable = source == VoiceSource.CLONED
        return VoiceCloneUsageResDto(usable, clone?.createdAt.takeIf { usable })
    }

    override fun isRegisteredVoice(providerVoiceId: String): Boolean =
        voiceCloneRepository.existsByProviderVoiceId(providerVoiceId) || voiceDeletionRepository.existsByProviderVoiceId(providerVoiceId)

    // AI 서비스 호출(최대 60초) 동안 DB 트랜잭션을 잡지 않는다. 횟수 기록은 recordCloneSynthesis가 먼저 커밋한다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun synthesize(reqDto: SynthesizeClonedSpeechReqDto): SynthesizedSpeechResDto {
        val clone = voiceCloneRepository.findByMemberId(reqDto.ownerId)
        val source =
            resolveVoiceSource(
                isSelfOrConnected = reqDto.requesterId == reqDto.ownerId || isConnected(reqDto.requesterId, reqDto.ownerId),
                hasClone = clone != null,
                ownerAgreed = isVoiceAllowed(reqDto.requesterId, reqDto.ownerId),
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

    /** 저장하지 못한 음색을 공급자에서 지운다. 실패하면 삭제 대기 행을 남겨 VoiceDeletionWorker가 다시 지운다. */
    private fun discardUnsavedVoice(
        memberId: Long,
        voiceId: String,
    ) {
        try {
            aiVoiceCloneClient.deleteVoice(voiceId)
        } catch (e: Exception) {
            try {
                voiceDeletionRepository.save(VoiceDeletion(providerVoiceId = voiceId))
            } catch (saveFailure: Exception) {
                // AI 서비스와 DB가 모두 실패했다. 이 로그가 남은 음색을 찾을 유일한 단서라 음색 ID를 남긴다.
                log.error("Failed to delete or enqueue unsaved voice memberId={} voiceId={}", memberId, voiceId, saveFailure)
            }
        }
    }

    /** 별도 동의가 남아 있고, 요청한 자녀의 클론을 끄지 않았어야 한다. */
    private fun isVoiceAllowed(
        requesterId: Long,
        ownerId: Long,
    ): Boolean = consentService.isAgreed(ownerId, ConsentType.VOICE_CLONE) && ownerId !in cloneService.findPausedParentIds(requesterId)

    private fun isConnected(
        memberA: Long,
        memberB: Long,
    ): Boolean {
        val (low, high) = canonicalPair(memberA, memberB)
        return connectionRepository.findByMemberLowIdAndMemberHighId(low, high) != null
    }
}

private fun VoiceClone?.toResDto() = VoiceCloneResDto(registered = this != null, createdAt = this?.createdAt)
