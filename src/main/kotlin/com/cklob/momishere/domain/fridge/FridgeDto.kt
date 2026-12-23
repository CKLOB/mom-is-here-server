package com.cklob.momishere.domain.fridge

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Size
import java.math.BigDecimal
import java.time.Instant

data class UpdateFridgeScanIngredientsReqDto(
    @field:NotEmpty(message = "ingredients는 1개 이상이어야 합니다.")
    @field:Size(max = 100, message = "ingredients는 100개 이하여야 합니다.")
    val ingredients: List<String>,
)

data class FridgeScanResDto(
    val id: Long,
    val ingredients: List<String>,
    val createdAt: Instant,
    @Schema(description = "ingredients와 같은 재료에 분량과 불확실 표시를 붙인 목록입니다. 순서도 같습니다.")
    val candidates: List<FridgeCandidateResDto>,
    @Schema(description = "true면 사진을 읽지 못한 것입니다. false인데 재료가 비어 있으면 사진에 보이는 재료가 없는 것입니다.")
    val recognitionFailed: Boolean,
)

data class FridgeCandidateResDto(
    val name: String,
    @Schema(description = "사진으로 짐작한 대략의 수량입니다. 모르면 비어 있습니다.")
    val quantity: BigDecimal? = null,
    val unit: String? = null,
    @Schema(description = "가려지거나 흐려 확실하지 않은 후보입니다. 사용자가 확인해야 합니다.")
    val uncertain: Boolean = false,
)

data class RecommendRecipeReqDto(
    @field:NotEmpty(message = "ingredients는 1개 이상이어야 합니다.")
    @field:Size(max = 100, message = "ingredients는 100개 이하여야 합니다.")
    val ingredients: List<String>,
    @Schema(description = "추천에서 뺄 요리 이름입니다. 최근에 추천한 요리를 보냅니다. 뺀 만큼 결과가 줄고 모두 빠지면 빈 목록입니다.")
    @field:Size(max = 50, message = "excludeTitles는 50개 이하여야 합니다.")
    val excludeTitles: List<String> = emptyList(),
    @Schema(description = "손질부터 완성까지 걸리는 최대 시간입니다. 단위는 분입니다. 이 시간을 넘거나 시간을 모르는 요리는 뺍니다. 맞는 요리가 없으면 빈 목록입니다.")
    @field:Min(5, message = "maxCookMinutes는 5 이상이어야 합니다.")
    @field:Max(1440, message = "maxCookMinutes는 1440 이하여야 합니다.")
    val maxCookMinutes: Int? = null,
)

enum class RecipeSource {
    FAMILY,
    COMMON,
}

data class RecipeAmountResDto(
    val name: String,
    @Schema(description = "수량입니다. 정하지 않은 양(예: 소금 약간)이면 비어 있습니다.")
    val quantity: BigDecimal? = null,
    val unit: String? = null,
)

enum class UnusedReason {
    /** 음식이지만 이 요리에 쓰지 않는다. */
    NOT_USED,

    /** 음식 재료가 아니라 어떤 요리에도 쓰지 않는다. */
    NOT_FOOD,
}

data class UnusedIngredientResDto(
    val name: String,
    @Schema(description = "NOT_USED는 이 요리에 쓰지 않는 음식, NOT_FOOD는 음식 재료가 아닌 것입니다.")
    val reason: UnusedReason,
)

data class RecipeRecommendationResDto(
    @Schema(description = "FAMILY는 가족이 승인한 레시피 그대로, COMMON은 AI가 제안한 일반 요리입니다.")
    val source: RecipeSource,
    @Schema(description = "source가 FAMILY일 때의 가족 레시피 ID입니다.")
    val familyRecipeId: Long? = null,
    val title: String,
    @Schema(description = "필요한 재료 전체입니다.")
    val ingredients: List<RecipeAmountResDto>,
    @Schema(description = "보유 재료에 없는 재료입니다.")
    val missingIngredients: List<RecipeAmountResDto>,
    @Schema(description = "조리 단계입니다. 순서대로입니다.")
    val steps: List<String>,
    @Schema(description = "손질부터 완성까지 걸리는 대략의 시간입니다. 단위는 분입니다. 가족이 적은 시간이 있으면 그 값이고 없으면 AI가 어림한 값입니다. 모르면 비어 있습니다.")
    val cookMinutes: Int? = null,
    @Schema(description = "요청한 ingredients 가운데 이 요리에 쓰는 재료입니다. 적은 이름 그대로입니다. 쓴 재료를 모르면 unusedIngredients와 함께 null입니다.")
    val usedIngredients: List<String>? = null,
    @Schema(description = "요청한 ingredients 가운데 이 요리에 쓰지 않는 재료입니다. usedIngredients와 겹치지 않고 둘을 합치면 요청한 재료 전체입니다.")
    val unusedIngredients: List<UnusedIngredientResDto>? = null,
)
