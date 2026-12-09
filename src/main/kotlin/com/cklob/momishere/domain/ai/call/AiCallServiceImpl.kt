package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.GetAiStyleReqDto
import com.cklob.momishere.domain.ai.voice.OpenAiSpeechClient
import com.cklob.momishere.domain.ai.voice.OpenAiSpeechProperties
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
class AiCallServiceImpl(
    private val aiCallRepository: AiCallRepository,
    private val aiStyleService: AiStyleService,
    private val routineService: RoutineService,
    private val openAiSpeechClient: OpenAiSpeechClient,
    private val properties: OpenAiSpeechProperties,
) : AiCallService {
    private val log = LoggerFactory.getLogger(javaClass)

    // 공급자 호출은 트랜잭션 밖에서 하고, 저장은 save 한 번으로 끝낸다.
    override fun start(reqDto: StartAiCallReqDto): AiCallStartResDto {
        val voice = if (reqDto.persona == CallPersona.MOM) properties.momVoice else properties.dadVoice
        val instructions =
            buildCallInstructions(reqDto.persona, aiStyleService.getPromptInstruction(GetAiStyleReqDto(reqDto.memberId)))
        val startedNanos = System.nanoTime()
        val secret = openAiSpeechClient.createRealtimeClientSecret(buildClientSecretRequest(properties.realtimeModel, voice, instructions))
        val setupLatencyMs = ((System.nanoTime() - startedNanos) / 1_000_000).toInt()
        val call =
            aiCallRepository.save(
                AiCall(
                    memberId = reqDto.memberId,
                    persona = reqDto.persona,
                    model = properties.realtimeModel,
                    setupLatencyMs = setupLatencyMs,
                ),
            )
        log.info("AI call started callId={} setupLatencyMs={}", call.id, setupLatencyMs)
        return AiCallStartResDto(
            callId = requireNotNull(call.id),
            notice = AI_CALL_NOTICE,
            clientSecret = secret.value,
            clientSecretExpiresAt = secret.expiresAt,
            connectUrl = "${properties.baseUrl}/v1/realtime/calls",
            model = properties.realtimeModel,
        )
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

    @Transactional
    override fun endStaleCalls(): Int {
        val maxCallDuration = properties.realtimeMaxCallDuration
        val calls = aiCallRepository.findAllByEndedAtIsNullAndStartedAtBefore(staleCallCutoff(Instant.now(), maxCallDuration))
        calls.forEach { it.autoEnd(maxCallDuration) }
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
