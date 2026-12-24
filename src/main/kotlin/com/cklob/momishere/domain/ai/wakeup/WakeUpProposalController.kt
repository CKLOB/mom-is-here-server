package com.cklob.momishere.domain.ai.wakeup

import com.cklob.momishere.domain.ai.action.ActionResult
import com.cklob.momishere.domain.ai.action.toDeviceCapabilities
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "깨워줄지 묻는 제안")
@RestController
@RequestMapping("/v1/wake-up-proposals/{proposalId}")
@ConditionalOnProperty(prefix = "ai.actions", name = ["enabled", "device"], havingValue = "true")
class WakeUpProposalController(
    private val wakeUpProposalService: WakeUpProposalService,
) {
    @Operation(summary = "제안 조회", description = "알림에서 연 제안의 지금 상태입니다. 일정을 지워 없어진 제안과 다른 회원의 제안은 404입니다.")
    @GetMapping
    fun find(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable proposalId: Long,
    ): WakeUpProposalResDto = wakeUpProposalService.find(memberId, proposalId)

    @Operation(
        summary = "수락",
        description =
            "알람을 폰에 맡깁니다. 응답의 device를 폰이 실행하고 /v1/ai-actions/{actionId}/device-result로 결과를 알립니다. " +
                "이미 수락했으면 그 알람의 지금 결과를 주고, 쓸 수 없는 제안이면 NOT_ALLOWED입니다.",
    )
    @PostMapping("/accept")
    fun accept(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable proposalId: Long,
        @Valid @RequestBody reqDto: AcceptWakeUpProposalReqDto,
    ): ActionResult = wakeUpProposalService.accept(memberId, proposalId, reqDto.time, toDeviceCapabilities(reqDto.deviceCapabilities))

    @Operation(summary = "거절", description = "이 제안을 닫습니다. 이미 수락했거나 지난 제안은 바꾸지 않고 지금 상태를 줍니다.")
    @PostMapping("/decline")
    fun decline(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable proposalId: Long,
    ): WakeUpProposalResDto = wakeUpProposalService.decline(memberId, proposalId)
}
