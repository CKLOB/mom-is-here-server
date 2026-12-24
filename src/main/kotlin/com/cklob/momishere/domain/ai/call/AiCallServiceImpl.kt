package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.GetAiStyleReqDto
import com.cklob.momishere.domain.ai.action.AiActionProperties
import com.cklob.momishere.domain.ai.action.DeviceCapability
import com.cklob.momishere.domain.ai.action.toDeviceCapabilities
import com.cklob.momishere.domain.ai.chat.ChatService
import com.cklob.momishere.domain.ai.chat.FindCallHistoryReqDto
import com.cklob.momishere.domain.ai.clone.CloneService
import com.cklob.momishere.domain.ai.clone.FindUsableProfileReqDto
import com.cklob.momishere.domain.ai.clone.ListClonesReqDto
import com.cklob.momishere.domain.ai.clone.ParentLabel
import com.cklob.momishere.domain.ai.context.AiRecordsProperties
import com.cklob.momishere.domain.ai.context.LifeContextService
import com.cklob.momishere.domain.ai.memory.MemoryService
import com.cklob.momishere.domain.ai.persona.AiPersonaIdReqDto
import com.cklob.momishere.domain.ai.persona.AiPersonaService
import com.cklob.momishere.domain.ai.voice.DefaultVoiceOption
import com.cklob.momishere.domain.ai.voice.DefaultVoiceProperties
import com.cklob.momishere.domain.ai.voiceclone.VoiceCloneService
import com.cklob.momishere.domain.ai.voiceclone.VoiceSource
import com.cklob.momishere.domain.ai.wakeup.WakeUpProposalService
import com.cklob.momishere.domain.ai.websearch.WebSearchService
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.checkincall.CheckInCallService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.ai.AiServiceProperties
import com.cklob.momishere.global.ai.CallTicketIssuer
import com.cklob.momishere.global.ai.CallVoice
import com.cklob.momishere.global.ai.client.models.CallContext
import com.cklob.momishere.global.ai.client.models.ChatTurn
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant

// 통화 기록의 model 열 값. 음성·대화 모델은 AI 서비스가 고르므로 server는 알지 못한다.
private const val AI_CALL_MODEL = "ai-service"

/**
 * 웹에서 찾을 수 있는 통화 하나를 하루 한도에서 몇 번으로 셀지. 통화를 시작할 때 센다.
 * ponytail: 실제로 찾은 횟수가 아니다. AI가 통화가 끝난 뒤 횟수를 알려 주는 길이 생기면 그 값으로 바꾼다.
 */
const val SEARCHES_PER_CALL = 3

@Service
class AiCallServiceImpl(
    private val aiCallRepository: AiCallRepository,
    private val aiStyleService: AiStyleService,
    private val routineService: RoutineService,
    private val cloneService: CloneService,
    private val aiPersonaService: AiPersonaService,
    private val connectService: ConnectService,
    private val voiceCloneService: VoiceCloneService,
    private val checkInCallService: CheckInCallService,
    private val memberService: MemberService,
    private val chatService: ChatService,
    private val lifeContextService: LifeContextService,
    private val callMemoService: CallMemoService,
    private val memoryService: MemoryService,
    private val wakeUpProposalService: WakeUpProposalService,
    private val webSearchService: WebSearchService,
    private val callTicketIssuer: CallTicketIssuer,
    private val properties: AiServiceProperties,
    private val actionProperties: AiActionProperties,
    private val recordsProperties: AiRecordsProperties,
    private val transactionTemplate: TransactionTemplate,
    private val defaultVoices: DefaultVoiceProperties,
) : AiCallService {
    private val log = LoggerFactory.getLogger(javaClass)

    // 통화 기록 저장과 티켓 발급을 한 트랜잭션으로 묶어, 티켓을 못 만들면(503) 열린 통화가 남지 않게 한다.
    override fun start(reqDto: StartAiCallReqDto): AiCallStartResDto = startCall(withCheckInCaller(reqDto))

    /** 앱은 안부 전화를 받으면 늘 기본 AI 엄마로 시작한다. 상대를 고르지 않았으면 전화가 울릴 때 보인 사람이 말하게 한다. */
    private fun withCheckInCaller(reqDto: StartAiCallReqDto): StartAiCallReqDto {
        val picked = reqDto.persona != CallPersona.MOM || reqDto.cloneId != null || reqDto.personaId != null
        if (reqDto.checkInCallId == null || picked) return reqDto
        val caller = checkInCallService.findCaller(reqDto.memberId)
        return reqDto.copy(
            persona = if (caller.parentLabel == ParentLabel.DAD) CallPersona.DAD else CallPersona.MOM,
            cloneId = caller.clone?.id,
            voiceOwnerId = reqDto.voiceOwnerId ?: caller.clone?.parentMemberId,
        )
    }

    private fun startCall(reqDto: StartAiCallReqDto): AiCallStartResDto {
        val startedNanos = System.nanoTime()
        val connectUrl =
            properties.callWsUrl.takeIf { it.isNotBlank() } ?: run {
                log.warn("AI_CALL_WS_URL is not set")
                throw ExpectedException("통화를 잠시 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.SERVICE_UNAVAILABLE)
            }
        val customPersona = reqDto.personaId?.let { aiPersonaService.findOwnedForPrompt(AiPersonaIdReqDto(reqDto.memberId, it)) }
        val style = customPersona?.tonePreset ?: aiStyleService.get(GetAiStyleReqDto(reqDto.memberId)).style
        val persona = customPersona?.let { callPersonaFor(it.relationLabel, reqDto.persona) } ?: reqDto.persona
        val profile =
            reqDto.cloneId?.let { cloneService.findUsableProfile(FindUsableProfileReqDto(reqDto.memberId, it)) } ?: emptyList()
        val usableCloneId = reqDto.cloneId.takeIf { profile.isNotEmpty() }
        val familyItemIds = mutableSetOf<Long>()
        val context =
            CallContext(
                style = style.toCallStyle(),
                parentProfile = toParentProfile(persona, profile),
                familyId = findFamilyParentId(reqDto.memberId, usableCloneId)?.toString(),
                customPersona = customPersona?.toCustomPersona(),
                history = findHistory(reqDto.memberId, usableCloneId, reqDto.personaId, familyItemIds),
                lifeContext = lifeContextService.build(reqDto.memberId, usableCloneId, familyItemIds = familyItemIds),
            )
        val voice =
            reqDto.voiceOwnerId
                ?.let { voiceCloneService.findCallVoiceId(reqDto.memberId, it) }
                ?.let { CallVoice(it, VoiceSource.CLONED) }
                ?: customPersona?.voiceKey?.let(::findDefaultVoice)
                ?: customPersona?.let { findFirstDefaultVoice(relationGroupFor(it.relationLabel, persona)) }
        val language = memberService.findLanguage(reqDto.memberId)
        val capabilities = reqDto.deviceCapabilities.takeIf { actionProperties.usableInCalls && actionProperties.deviceUsable }
        // 통화에서 들은 사실은 통화 요약과 함께 가져오므로 요약을 남기는 통화에서만 기억한다.
        val remember = callMemoService.isEnabled() && memoryService.isActive(reqDto.memberId)
        val (call, issued) =
            requireNotNull(
                transactionTemplate.execute {
                    val saved =
                        aiCallRepository.save(
                            AiCall(
                                memberId = reqDto.memberId,
                                persona = persona,
                                model = AI_CALL_MODEL,
                                setupLatencyMs = ((System.nanoTime() - startedNanos) / 1_000_000).toInt(),
                                deviceCapabilities = capabilities?.map { it.name },
                            ),
                        )
                    val savedId = requireNotNull(saved.id)
                    reqDto.checkInCallId?.let { checkInCallId ->
                        checkInCallService.accept(reqDto.memberId, checkInCallId, savedId)
                    }
                    saved to
                        callTicketIssuer.issue(
                            userId = reqDto.memberId,
                            callSessionId = savedId.toString(),
                            context = context,
                            persona = persona.toTicketPersona(),
                            voice = voice,
                            language = language,
                            checkIn = reqDto.checkInCallId != null,
                            keepMemo = callMemoService.open(savedId, reqDto.memberId, usableCloneId, familyItemIds),
                            remember = remember,
                            canAct = actionProperties.usableInCalls,
                            deviceCapabilities = capabilities,
                            // 티켓을 못 만들면 꺼낸 것으로 남지 않게 같은 트랜잭션에서 꺼낸다.
                            wakeUpProposal =
                                if (DeviceCapability.ALARM in capabilities.orEmpty()) {
                                    wakeUpProposalService.takeForCall(reqDto.memberId)
                                } else {
                                    null
                                },
                            // 비밀값이 없으면 통화에서 온 요청을 모두 거절한다.
                            canLookup = recordsProperties.enabled && actionProperties.token.isNotBlank(),
                            // 티켓을 못 만들면 센 횟수도 되돌린다.
                            canSearch = webSearchService.reserve(reqDto.memberId, SEARCHES_PER_CALL) != null,
                        )
                },
            )
        log.info(
            "AI call started callId={} setupLatencyMs={} clone={} voice={}",
            call.id,
            call.setupLatencyMs,
            profile.isNotEmpty(),
            voice?.source,
        )
        return AiCallStartResDto(
            callId = requireNotNull(call.id),
            notice =
                listOfNotNull(
                    if (callMemoService.isEnabled()) AI_CALL_MEMO_NOTICE else AI_CALL_NOTICE,
                    AI_CALL_MEMORY_NOTICE.takeIf { remember },
                ).joinToString(" "),
            connectUrl = connectUrl,
            ticket = issued.ticket,
            ticketExpiresAt = issued.expiresAt,
            context = issued.context,
            voiceSource = voice?.source ?: VoiceSource.DEFAULT,
        )
    }

    private fun findDefaultVoice(key: String): CallVoice? = defaultVoices.find(key)?.let(::toCallVoiceIfNotRegistered)

    /** 회원이 목소리를 따로 안 골랐으면, 그 관계로 나눠 둔 첫 번째 기본 목소리를 쓴다. 없으면 null이라 엄마·아빠 기본 음성으로 이어진다. */
    private fun findFirstDefaultVoice(group: RelationGroup): CallVoice? =
        defaultVoices.options.firstOrNull { it.relation == group }?.let(::toCallVoiceIfNotRegistered)

    // startCall과 같은 순서다. 페르소나 통화는 앱이 늘 MOM을 보내므로(line 102 참고) requested도 MOM으로 둔다.
    override fun findVoice(
        memberId: Long,
        voiceOwnerId: Long?,
        personaId: Long?,
    ): CallVoice? {
        val customPersona = personaId?.let { aiPersonaService.findOwnedForPrompt(AiPersonaIdReqDto(memberId, it)) }
        return voiceOwnerId
            ?.let { voiceCloneService.findCallVoiceId(memberId, it) }
            ?.let { CallVoice(it, VoiceSource.CLONED) }
            ?: customPersona?.voiceKey?.let(::findDefaultVoice)
            ?: customPersona?.let { findFirstDefaultVoice(relationGroupFor(it.relationLabel, CallPersona.MOM)) }
    }

    // 설정에 회원이 등록한 음색이 섞이면 합성 음성 안내 없이 그 목소리로 말하게 된다. 그 음성은 쓰지 않는다.
    private fun toCallVoiceIfNotRegistered(option: DefaultVoiceOption): CallVoice? {
        if (voiceCloneService.isRegisteredVoice(option.voiceId)) {
            log.error("Default voice is a registered voice, ignoring key={}", option.key)
            return null
        }
        return CallVoice(option.voiceId, VoiceSource.DEFAULT)
    }

    // 이력은 있으면 좋은 정보라 조회가 실패해도 이력 없이 통화를 시작한다. 대화 내용이 로그에 남지 않게 예외 종류만 적는다.
    private fun findHistory(
        memberId: Long,
        usableCloneId: Long?,
        personaId: Long?,
        familyItemIds: MutableSet<Long>,
    ): List<ChatTurn>? =
        try {
            chatService.findCallHistory(FindCallHistoryReqDto(memberId, usableCloneId, personaId), familyItemIds).ifEmpty { null }
        } catch (e: Exception) {
            log.warn("AI call history lookup failed error={}", e.javaClass.simpleName)
            null
        }

    // familyId: 클론을 쓰면 그 클론의 부모, 아니면 클론을 끄지 않은 부모 중 가장 먼저 연결된 부모다. 그런 부모가 없으면 null이라 공통 지식만 쓴다.
    private fun findFamilyParentId(
        memberId: Long,
        usableCloneId: Long?,
    ): Long? {
        val pausedParentIds = cloneService.findPausedParentIds(memberId)
        return usableCloneId?.let { id -> cloneService.list(ListClonesReqDto(memberId)).firstOrNull { it.id == id }?.parentMemberId }
            ?: connectService
                .listConnections(memberId)
                .filter { it.relationType == RelationType.PARENT && it.parentMemberId == it.counterpartMemberId }
                .filter { it.counterpartMemberId !in pausedParentIds }
                .minByOrNull { it.id }
                ?.counterpartMemberId
    }

    @Transactional
    override fun end(reqDto: EndAiCallReqDto): AiCallResDto {
        val latency = summarizeLatency(reqDto.latenciesMs)
        val call = findOwnedCall(reqDto.callId, reqDto.memberId)
        call.end(latency, reqDto.bargeInCount)
        log.info(
            "AI call ended callId={} turns={} avgLatencyMs={} p95LatencyMs={} bargeIns={}",
            call.id,
            call.turnCount,
            call.avgLatencyMs,
            call.p95LatencyMs,
            call.bargeInCount,
        )
        return call.toResDto()
    }

    override fun registerTask(reqDto: RegisterCallTaskReqDto): RoutineResDto {
        findOwnedCall(reqDto.callId, reqDto.memberId)
        return routineService.createRoutine(reqDto.memberId, reqDto.routine)
    }

    override fun findOngoingMemberId(callId: Long): Long = findOngoingCall(callId).memberId

    override fun findOngoingCall(callId: Long): OngoingCallDto =
        aiCallRepository
            .findById(callId)
            .orElse(null)
            ?.takeIf {
                it.endedAt == null &&
                    !it.startedAt.isBefore(staleCallCutoff(Instant.now(), properties.callTicketTtl, properties.callMaxDuration))
            }?.let { OngoingCallDto(it.memberId, it.deviceCapabilities?.let(::toDeviceCapabilities)) }
            ?: throw ExpectedException("진행 중인 통화가 아닙니다.", HttpStatus.NOT_FOUND)

    @Transactional
    override fun endStaleCalls(): Int {
        val ticketTtl = properties.callTicketTtl
        val maxCallDuration = properties.callMaxDuration
        val calls = aiCallRepository.findAllByEndedAtIsNullAndStartedAtBefore(staleCallCutoff(Instant.now(), ticketTtl, maxCallDuration))
        calls.forEach { it.autoEnd(latestCallEnd(it.startedAt, ticketTtl, maxCallDuration)) }
        if (calls.isNotEmpty()) log.info("AI calls auto-ended count={}", calls.size)
        return calls.size
    }

    // 다른 사용자의 통화는 있는지도 드러내지 않도록 404로 응답한다.
    private fun findOwnedCall(
        callId: Long,
        memberId: Long,
    ): AiCall =
        aiCallRepository.findByIdAndMemberId(callId, memberId)
            ?: throw ExpectedException("통화를 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
}
