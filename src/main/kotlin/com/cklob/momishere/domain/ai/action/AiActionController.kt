package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.call.AiCallService
import com.cklob.momishere.domain.ai.call.CallMemoService
import com.cklob.momishere.domain.ai.context.UNTRACKED_FAMILY_ITEM_ID
import com.cklob.momishere.domain.ai.voiceclone.toResponse
import io.swagger.v3.oas.annotations.Hidden
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "말로 시킨 일")
@RestController
@RequestMapping("/v1/ai-actions/{actionId}")
@ConditionalOnProperty(name = ["ai.actions.enabled"], havingValue = "true")
class AiActionController(
    private val aiActionService: AiActionService,
    private val alarmVoiceService: AlarmVoiceService,
) {
    @Operation(summary = "되돌리기", description = "한 일을 원래대로 되돌립니다. 한 번만 되고, 그 뒤에 대상이 바뀌었으면 덮어쓰지 않고 NOT_ALLOWED로 답합니다.")
    @PostMapping("/undo")
    fun undo(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable actionId: Long,
    ): ActionResult = aiActionService.undo(memberId, actionId)

    @Operation(summary = "확인", description = "NEEDS_CONFIRM으로 물어본 일을 합니다. 10분이 지났거나 대상이 바뀌었으면 하지 않습니다.")
    @PostMapping("/confirm")
    fun confirm(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable actionId: Long,
    ): ActionResult = aiActionService.confirm(memberId, actionId)

    @Operation(summary = "취소", description = "NEEDS_CONFIRM으로 물어본 일을 하지 않습니다.")
    @PostMapping("/cancel")
    fun cancel(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable actionId: Long,
    ): ActionResult = aiActionService.cancel(memberId, actionId)

    @Operation(
        summary = "폰이 한 일의 결과",
        description = "WAITING_DEVICE로 받은 일을 폰이 한 뒤 알립니다. 처음 알린 결과만 남고, 다시 알리면 그 결과를 줍니다. 폰에 맡긴 적이 없는 일이면 404입니다.",
    )
    @PostMapping("/device-result")
    fun reportDevice(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable actionId: Long,
        @Valid @RequestBody reqDto: DeviceResultReqDto,
    ): ActionResult = aiActionService.reportDevice(memberId, actionId, reqDto)

    @Operation(
        summary = "알람에 쓸 깨우는 말",
        description =
            "맞춘 알람에 쓸 깨우는 말을 mp3로 돌려줍니다. 문장은 서버가 정하고 음성은 저장하지 않습니다. " +
                "통화를 시작할 때와 같은 voiceOwnerId와 personaId를 보냅니다. " +
                "X-Voice-Source가 CLONED면 등록한 음색이고 하루 합성 횟수에 셉니다. " +
                "울리기 전인 본인의 SET_ALARM이 아니면 404입니다. 실패하면 앱은 기본 소리를 씁니다.",
    )
    @PostMapping("/voice")
    fun synthesizeAlarmVoice(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable actionId: Long,
        @RequestBody reqDto: AlarmVoiceReqDto,
    ): ResponseEntity<ByteArray> = alarmVoiceService.synthesize(memberId, actionId, reqDto).toResponse()
}

/** AI 서비스가 통화 중에 부른다. 인증은 SecurityConfig의 `/internal` 필터 체인이 하고, 회원은 요청이 아니라 통화에서 찾는다. */
@Hidden
@RestController
@RequestMapping("/internal/ai-calls/{callId}/actions")
@ConditionalOnProperty(name = ["ai.actions.enabled"], havingValue = "true")
class CallActionController(
    private val aiActionService: AiActionService,
    private val aiCallService: AiCallService,
    private val callMemoService: CallMemoService,
) {
    @PostMapping
    fun execute(
        @PathVariable callId: Long,
        @Valid @RequestBody reqDto: CallActionsReqDto,
    ): CallActionsResDto {
        val call = aiCallService.findOngoingCall(callId)
        val results =
            aiActionService.execute(call.memberId, "call:$callId:${reqDto.requestId}", reqDto.commands, call.deviceCapabilities)
        if (results.quotesFamily()) callMemoService.addFamilyItemIds(callId, setOf(UNTRACKED_FAMILY_ITEM_ID))
        return CallActionsResDto(results)
    }

    /** 폰에 맡긴 일이 지금 어떻게 됐는지. 앱이 결과를 알린 뒤 AI 서비스가 말할 때 쓴다. */
    @GetMapping("/{actionId}")
    fun findDeviceResult(
        @PathVariable callId: Long,
        @PathVariable actionId: Long,
    ): ActionResult = aiActionService.findDeviceResult(aiCallService.findOngoingCall(callId).memberId, actionId)
}
