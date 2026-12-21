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
            "통화 맥락 문자열(context), 통화 티켓(ticket), AI 서비스 WebSocket 주소(connectUrl)를 돌려줍니다. " +
                "앱은 connectUrl에 Authorization: Bearer <ticket> 헤더로 연결하고, 10초 안에 context 문자열을 바꾸지 않고 그대로 첫 텍스트 메시지로 보냅니다. " +
                "이후 마이크 PCM 프레임을 보내고 AI 음성을 받습니다. 발화 중단은 AI 서비스가 처리합니다. 통화는 녹음하지 않고, 서버는 음성과 대화 내용을 저장하지 않습니다.",
    )
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun start(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: StartAiCallBodyReqDto,
    ): AiCallStartResDto =
        aiCallService.start(
            StartAiCallReqDto(
                memberId = memberId,
                persona = requireNotNull(reqDto.persona),
                cloneId = reqDto.cloneId,
                voiceOwnerId = reqDto.voiceOwnerId,
                personaId = reqDto.personaId,
                checkInCallId = reqDto.checkInCallId,
            ),
        )

    @Operation(summary = "AI 엄빠 통화 종료", description = "AI 서비스가 보낸 턴별 Latency와 발화 중단(Interrupt) 수를 앱이 모아 기록하고 통화를 닫습니다.")
    @PostMapping("/{callId}/end")
    fun end(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable callId: Long,
        @Valid @RequestBody reqDto: EndAiCallBodyReqDto,
    ): AiCallResDto = aiCallService.end(EndAiCallReqDto(memberId, callId, reqDto.latenciesMs, reqDto.bargeInCount))

    @Operation(
        summary = "통화 중 제안된 작업 등록",
        description = "AI 서비스가 통화 종료 때 보낸 요약(CallSummaryMessage)의 작업 후보를 사용자가 앱에서 확인했을 때만 부릅니다. 확인 전에는 아무것도 저장하지 않습니다.",
    )
    @PostMapping("/{callId}/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    fun registerTask(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable callId: Long,
        @Valid @RequestBody reqDto: CreateRoutineReqDto,
    ): RoutineResDto = aiCallService.registerTask(RegisterCallTaskReqDto(memberId, callId, reqDto))
}
