package com.cklob.momishere.domain.fridge

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotEmpty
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

data class RecipeRecommendationResDto(
    val source: RecipeSource,
    @Schema(description = "source가 FAMILY일 때의 가족 레시피 ID입니다.")
    val familyRecipeId: Long? = null,
    @Schema(description = "source가 COMMON일 때의 공통 요리 지식 ID입니다.")
    val knowledgeDocumentId: Long? = null,
    val title: String,
    val matchedIngredients: List<String>,
    val sourceName: String,
    @Schema(description = "공통 요리 지식의 출처 주소입니다. 가족 레시피는 비어 있습니다.")
    val sourceUrl: String? = null,
)
