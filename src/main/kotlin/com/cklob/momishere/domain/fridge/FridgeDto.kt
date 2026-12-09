package com.cklob.momishere.domain.fridge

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

data class RecipeRecommendationResDto(
    val knowledgeDocumentId: Long,
    val title: String,
    val matchedIngredients: List<String>,
    val sourceName: String,
    val sourceUrl: String,
)
