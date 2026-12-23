package com.cklob.momishere.domain.briefing

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

data class ModifyBriefingItemReqDto(
    @field:NotBlank(message = "note는 필수입니다.")
    @field:Size(max = 300, message = "note는 300자 이하여야 합니다.")
    val note: String,
)

data class BriefingItemResDto(
    val id: Long,
    val sourceType: BriefingSourceType,
    val title: String,
    val reason: String,
    val priority: BriefingPriority,
    val status: BriefingStatus,
    val note: String?,
)

data class BriefingSummaryResDto(
    @Schema(description = "오늘의 요약 문구입니다. 할 일·일정·날씨가 모두 없으면 null입니다.")
    val summary: String?,
    @Schema(description = "AI가 쓴 문구면 true, 서버의 기본 문구거나 문구가 없으면 false입니다.")
    val aiGenerated: Boolean,
)

fun BriefingItem.toResDto() =
    BriefingItemResDto(
        id = requireNotNull(id),
        sourceType = sourceType,
        title = title,
        reason = reason,
        priority = priority,
        status = status,
        note = note,
    )
