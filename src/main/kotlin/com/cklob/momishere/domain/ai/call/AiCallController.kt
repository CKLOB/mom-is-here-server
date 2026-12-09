package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.domain.routine.CreateRoutineReqDto
import com.cklob.momishere.domain.routine.RoutineResDto
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Tag(name = "AI 통화")
@RestController
@RequestMapping("/v1/ai-calls")
class AiCallController(
    private val aiCallService: AiCallService,
) {
    @Operation(
        summary = "AI 엄빠 통화 시작",
        description =
            "OpenAI Realtime API 임시 키를 돌려줍니다. 앱은 clientSecret을 Bearer 토큰으로 connectUrl에 SDP offer를 보내 WebRTC로 연결하고, " +
                "연결 직후 response.create를 보내 AI가 notice를 먼저 말하게 합니다. 발화 중단은 세션 설정(semantic_vad)이 처리합니다. " +
                "통화는 녹음하지 않고, 서버는 음성과 대화 내용을 저장하지 않습니다.",
    )
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun start(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: StartAiCallBodyReqDto,
    ): AiCallStartResDto = aiCallService.start(StartAiCallReqDto(memberId, requireNotNull(reqDto.persona)))

    @Operation(summary = "AI 엄빠 통화 종료", description = "앱이 잰 턴별 응답 지연과 발화 중단 횟수를 기록하고 통화를 닫습니다.")
    @PostMapping("/{callId}/end")
    fun end(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable callId: Long,
        @Valid @RequestBody reqDto: EndAiCallBodyReqDto,
    ): AiCallResDto = aiCallService.end(EndAiCallReqDto(memberId, callId, reqDto.latenciesMs, reqDto.bargeInCount))

    @Operation(
        summary = "통화 중 제안된 작업 등록",
        description = "AI가 propose_task 도구로 제안한 작업을 사용자가 앱에서 확인했을 때만 부릅니다. 확인 전에는 아무것도 저장하지 않습니다.",
    )
    @PostMapping("/{callId}/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    fun registerTask(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable callId: Long,
        @Valid @RequestBody reqDto: CreateRoutineReqDto,
    ): RoutineResDto = aiCallService.registerTask(RegisterCallTaskReqDto(memberId, callId, reqDto))
}
