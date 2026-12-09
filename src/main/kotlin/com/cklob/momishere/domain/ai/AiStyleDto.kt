package com.cklob.momishere.domain.ai

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotNull

data class GetAiStyleReqDto(
    val memberId: Long,
)

data class UpdateAiStyleBodyReqDto(
    @Schema(description = "안내 스타일입니다.")
    @field:NotNull(message = "style은 필수입니다.")
    val style: AiStyle?,
)

data class UpdateAiStyleReqDto(
    val memberId: Long,
    val style: AiStyle,
)

data class AiStyleResDto(
    val style: AiStyle,
    @Schema(description = "스타일 이름입니다.")
    val label: String,
)

fun AiStyle.toResDto() = AiStyleResDto(style = this, label = label)
