package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.domain.ai.action.toDeviceCapabilities
import com.cklob.momishere.domain.routine.CreateRoutineReqDto
import com.cklob.momishere.domain.routine.RoutineResDto
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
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
    private val callMemoService: CallMemoService,
) {
    @Operation(
        summary = "AI 엄빠 통화 시작",
        description =
            "통화 맥락 문자열(context), 통화 티켓(ticket), AI 서비스 WebSocket 주소(connectUrl)를 돌려줍니다. " +
                "앱은 connectUrl에 Authorization: Bearer <ticket> 헤더로 연결하고, 10초 안에 context 문자열을 바꾸지 않고 그대로 첫 텍스트 메시지로 보냅니다. " +
                "이후 마이크 PCM 프레임을 보내고 AI 음성을 받습니다. 발화 중단은 AI 서비스가 처리합니다. 통화는 녹음하지 않고, 서버는 음성과 대화 내용을 저장하지 않습니다. " +
                "통화 요약 저장을 켠 서버는 요약과 정한 일만 90일 동안 저장합니다.",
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
                deviceCapabilities = toDeviceCapabilities(reqDto.deviceCapabilities),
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

    @Operation(
        summary = "통화 요약 목록",
        description = "최근 90일 통화의 요약과 정한 일을 최신순으로 최대 50개 돌려줍니다. 채팅에 카드로 보여 줄 때 씁니다. 저장을 켜지 않은 서버는 빈 배열입니다.",
    )
    @GetMapping("/summaries")
    fun listSummaries(
        @AuthenticationPrincipal memberId: Long,
    ): List<CallMemoResDto> = callMemoService.list(memberId)

    @Operation(summary = "통화 요약 삭제", description = "본인 통화의 요약과 정한 일을 지웁니다. 지운 요약은 다음 채팅과 통화에 쓰지 않습니다. 없으면 404입니다.")
    @DeleteMapping("/{callId}/summary")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteSummary(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable callId: Long,
    ) = callMemoService.delete(memberId, callId)
}
