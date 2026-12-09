package com.cklob.momishere.domain.pattern

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Instant

@Tag(name = "생활 패턴")
@RestController
@RequestMapping("/v1/patterns/{activityKey}")
class PatternController(
    private val patternService: PatternService,
) {
    @Operation(summary = "조회", description = "활동별 추정 주기와 다음 예정일을 봅니다.")
    @GetMapping
    fun get(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable activityKey: String,
    ): PatternResDto = patternService.getPattern(memberId, activityKey)

    @Operation(summary = "완료 기록", description = "완료를 기록하면 추정 주기와 다음 예정일이 갱신됩니다.")
    @PostMapping("/completions")
    fun recordCompletion(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable activityKey: String,
        @Valid @RequestBody reqDto: RecordCompletionReqDto,
    ): PatternResDto = patternService.recordCompletion(memberId, activityKey, reqDto.completedAt ?: Instant.now())

    @Operation(summary = "주기 직접 설정", description = "이후 완료 기록은 다음 예정일만 밀고 이 주기를 바꾸지 않습니다.")
    @PutMapping("/cycle")
    fun setUserCycle(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable activityKey: String,
        @Valid @RequestBody reqDto: SetUserCycleReqDto,
    ): PatternResDto = patternService.setUserCycle(memberId, activityKey, reqDto.cycleDays)
}
