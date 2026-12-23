package com.cklob.momishere.domain.briefing

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "생활 브리핑")
@RestController
@RequestMapping("/v1/briefings")
class BriefingController(
    private val briefingService: BriefingService,
) {
    @Operation(
        summary = "오늘의 브리핑 조회",
        description = "일정·날씨·미완료 작업을 합친 오늘의 브리핑입니다. 항목마다 근거와 우선순위가 있습니다. 조회할 때마다 바뀐 일정·루틴을 반영합니다.",
    )
    @GetMapping("/today")
    fun getToday(
        @AuthenticationPrincipal memberId: Long,
    ): List<BriefingItemResDto> = briefingService.getTodayBriefing(memberId)

    @Operation(
        summary = "오늘의 요약 문구 조회",
        description = "회원 언어와 말투로 쓴 한두 문장입니다. 할 일이 바뀌면 AI 문구 대신 남은 할 일로 만든 기본 문구를 줍니다.",
    )
    @GetMapping("/today/summary")
    fun getTodaySummary(
        @AuthenticationPrincipal memberId: Long,
    ): BriefingSummaryResDto = briefingService.getTodaySummary(memberId)

    @Operation(summary = "항목 수락", description = "했다고 표시합니다. 루틴 항목이면 루틴도 완료하고 다음 예정일을 다시 계산합니다.")
    @PostMapping("/items/{itemId}/accept")
    fun accept(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable itemId: Long,
    ): BriefingItemResDto = briefingService.accept(memberId, itemId)

    @Operation(summary = "항목 제외")
    @PostMapping("/items/{itemId}/exclude")
    fun exclude(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable itemId: Long,
    ): BriefingItemResDto = briefingService.exclude(memberId, itemId)

    @Operation(summary = "항목 수정", description = "사용자 메모를 남기고 상태를 수정으로 바꿉니다.")
    @PatchMapping("/items/{itemId}")
    fun modify(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable itemId: Long,
        @Valid @RequestBody reqDto: ModifyBriefingItemReqDto,
    ): BriefingItemResDto = briefingService.modify(memberId, itemId, reqDto.note)
}
