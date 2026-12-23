package com.cklob.momishere.domain.fridge

import com.cklob.momishere.domain.knowhow.family.FamilyRecipeKind
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeResDto
import com.cklob.momishere.global.ai.client.models.Amount
import com.cklob.momishere.global.ai.client.models.AppFridgeSchemasFamilyRecipe
import com.cklob.momishere.global.ai.client.models.Dish
import com.cklob.momishere.global.ai.client.models.RecipeRequest

private const val MAX_FAMILY_RECIPES = 20

/** 승인된 가족 레시피 중 AI 서비스가 받을 수 있는 것만 담는다: 조리법이고 재료와 단계가 있어야 한다. */
fun toAiRecipeRequest(
    ingredients: List<String>,
    familyRecipes: List<FamilyRecipeResDto>,
    excludeTitles: List<String> = emptyList(),
    maxCookMinutes: Int? = null,
): RecipeRequest =
    RecipeRequest(
        ingredients = ingredients.map { Amount(name = it) },
        familyRecipes =
            familyRecipes
                .filter { it.kind == FamilyRecipeKind.RECIPE && it.ingredients.isNotEmpty() && it.steps.isNotEmpty() }
                .take(MAX_FAMILY_RECIPES)
                .map { recipe ->
                    // 가족 레시피 분량은 "반 모"처럼 글이어서 AI의 숫자 수량으로 바꾸지 않고 재료 이름만 보낸다.
                    AppFridgeSchemasFamilyRecipe(
                        title = recipe.title.take(100),
                        ingredients = recipe.ingredients.map { Amount(name = it.name) },
                        steps = recipe.steps,
                        cookMinutes = recipe.cookMinutes,
                    )
                },
        excludeTitles = excludeTitles.ifEmpty { null },
        maxCookMinutes = maxCookMinutes,
    )

/** AI가 돌려준 요리를 앱 응답으로 바꾼다. 가족 레시피는 제목이 같은 가족 레시피 ID를 붙인다. */
fun toRecommendations(
    dishes: List<Dish>,
    familyRecipes: List<FamilyRecipeResDto>,
): List<RecipeRecommendationResDto> =
    dishes.map { dish ->
        val family = dish.source == Dish.Source.FAMILY
        RecipeRecommendationResDto(
            source = if (family) RecipeSource.FAMILY else RecipeSource.COMMON,
            familyRecipeId = if (family) familyRecipes.firstOrNull { it.title.take(100) == dish.name }?.id else null,
            title = dish.name,
            ingredients = dish.ingredients.map { it.toResDto() },
            missingIngredients = dish.missingIngredients.map { it.toResDto() },
            steps = dish.steps,
            cookMinutes = dish.cookMinutes,
        )
    }

/** 시간을 모르는 요리는 조건에 맞는다고 말할 수 없어 뺀다. 시간 조건을 모르는 옛 AI의 응답은 모두 빠진다. */
fun fitsCookTime(
    dish: Dish,
    maxCookMinutes: Int?,
): Boolean = maxCookMinutes == null || dish.cookMinutes.let { it != null && it <= maxCookMinutes }

/** 같은 요리도 AI가 띄어쓰기를 다르게 쓸 수 있어 공백과 대소문자를 무시하고 비교한다. */
fun isExcludedDish(
    title: String,
    excludeTitles: List<String>,
): Boolean = excludeTitles.any { compactTitle(it.take(100)) == compactTitle(title) }

private fun compactTitle(title: String) = title.lowercase().filterNot { it.isWhitespace() }

private fun Amount.toResDto() = RecipeAmountResDto(name = name, quantity = quantity, unit = unit)
