package com.cklob.momishere.domain.lifepattern

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "생활 패턴 분석")
@RestController
@RequestMapping("/v1/life-patterns")
class LifePatternController(
    private val lifePatternService: LifePatternService,
) {
    @Operation(summary = "분석 조회", description = "이번 주 요약, 루틴별 요일·시간대와 미룬 기록, 내일 일정 수와 제안 하나를 봅니다. 제안은 구매 기록도 씁니다. 본인 기록만 씁니다.")
    @GetMapping
    fun get(
        @AuthenticationPrincipal memberId: Long,
    ): LifePatternResDto = lifePatternService.getLifePattern(memberId)

    @Operation(summary = "분석 켜기·끄기", description = "끄면 분석과 제안을 멈추고 미룬 기록을 지웁니다. 루틴과 완료·구매 기록은 그대로입니다.")
    @PutMapping("/setting")
    fun updateSetting(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: UpdateLifePatternSettingReqDto,
    ): LifePatternResDto = lifePatternService.updateSetting(memberId, requireNotNull(reqDto.enabled))

    @Operation(summary = "바쁜 날 제안 수락", description = "내일로 잡힌 루틴의 예정일을 오늘로 하루 당깁니다. 여러 번 보내도 한 번만 바뀝니다.")
    @PostMapping("/busy-day/accept")
    fun acceptBusyDay(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: AcceptBusyDayReqDto,
    ): LifePatternResDto = lifePatternService.acceptBusyDay(memberId, requireNotNull(reqDto.routineId))

    @Operation(summary = "바쁜 날 제안 거절", description = "예정일은 그대로 두고 오늘은 다시 제안하지 않습니다.")
    @PostMapping("/busy-day/reject")
    fun rejectBusyDay(
        @AuthenticationPrincipal memberId: Long,
    ): LifePatternResDto = lifePatternService.rejectBusyDay(memberId)

    @Operation(summary = "다시 살 때 제안 수락", description = "제안한 물품을 장보기 목록에 담습니다. 여러 번 보내도 한 번만 담습니다.")
    @PostMapping("/repurchase/accept")
    fun acceptRepurchase(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: AnswerRepurchaseReqDto,
    ): LifePatternResDto = lifePatternService.acceptRepurchase(memberId, requireNotNull(reqDto.purchaseId))

    @Operation(summary = "다시 살 때 제안 거절", description = "장보기 목록은 그대로 두고 그 물품은 한동안 다시 제안하지 않습니다.")
    @PostMapping("/repurchase/reject")
    fun rejectRepurchase(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: AnswerRepurchaseReqDto,
    ): LifePatternResDto = lifePatternService.rejectRepurchase(memberId, requireNotNull(reqDto.purchaseId))
}
