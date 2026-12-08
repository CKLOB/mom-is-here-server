package com.cklob.momishere.domain.briefing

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
