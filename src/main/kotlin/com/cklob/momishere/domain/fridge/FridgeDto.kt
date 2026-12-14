package com.cklob.momishere.domain.fridge

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotEmpty
import java.math.BigDecimal
import java.time.Instant

data class UpdateFridgeScanIngredientsReqDto(
    @field:NotEmpty(message = "ingredients는 1개 이상이어야 합니다.")
    val ingredients: List<String>,
)

data class FridgeScanResDto(
    val id: Long,
    val ingredients: List<String>,
    val createdAt: Instant,
)

data class RecommendRecipeReqDto(
    @field:NotEmpty(message = "ingredients는 1개 이상이어야 합니다.")
    val ingredients: List<String>,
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
)
