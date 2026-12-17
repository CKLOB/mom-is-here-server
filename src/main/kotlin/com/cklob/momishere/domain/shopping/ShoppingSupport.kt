package com.cklob.momishere.domain.shopping

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.temporal.ChronoUnit

const val PANTRY_REPURCHASE_SUGGESTION_DAYS = 14L
const val MAX_PANTRY_SUGGESTIONS = 10

fun normalizeItemName(name: String): String = name.trim().lowercase()

/**
 * 레시피 재료 중 보유하지 않은 것만 남긴다. 재료 목록 자체의 중복도 제거하고, 원래 표기(대소문자 등)는 처음 나온 것을 쓴다.
 */
fun missingIngredients(
    ingredients: List<String>,
    ownedNames: Collection<String>,
): List<String> {
    val owned = ownedNames.map { normalizeItemName(it) }.toSet()
    val seen = mutableSetOf<String>()
    return ingredients.filter { ingredient ->
        val normalized = normalizeItemName(ingredient)
        normalized.isNotEmpty() && normalized !in owned && seen.add(normalized)
    }
}

fun productSearchUrl(itemName: String): String {
    val encoded = URLEncoder.encode(itemName, StandardCharsets.UTF_8)
    return "https://search.shopping.naver.com/search/all?query=$encoded"
}

/**
 * 보유 여부를 물어볼 재료 후보 목록을 만든다.
 * 1순위: 레시피에서 담은 미구매 항목 (최신순)
 * 2순위: 과거에 구매 체크한 항목 중 [PANTRY_REPURCHASE_SUGGESTION_DAYS]일 이상 지난 항목 (최신 구매순)
 * 이미 보유 확인(owned_item)된 재료는 제외한다.
 */
fun buildPantrySuggestions(
    shoppingItems: List<ShoppingItem>,
    ownedItems: List<OwnedItem>,
    now: Instant,
    limit: Int = MAX_PANTRY_SUGGESTIONS,
): List<PantrySuggestionResDto> {
    val ownedNormalized = ownedItems.map { normalizeItemName(it.name) }.toSet()
    val uncheckedNormalized = shoppingItems.filter { !it.checked }.map { normalizeItemName(it.name) }.toSet()
    val seen = mutableSetOf<String>()
    val suggestions = mutableListOf<PantrySuggestionResDto>()

    shoppingItems
        .asSequence()
        .filter { !it.checked && it.source == ItemSource.RECIPE }
        .sortedByDescending { it.createdAt }
        .forEach { item ->
            val normalized = normalizeItemName(item.name)
            if (normalized.isNotEmpty() && normalized !in ownedNormalized && seen.add(normalized)) {
                suggestions.add(
                    PantrySuggestionResDto(
                        name = item.name.trim(),
                        reason = recipeSuggestionReason(item.sourceName),
                        relatedRecipeId = null,
                    ),
                )
            }
        }

    shoppingItems
        .asSequence()
        .filter { it.checked && normalizeItemName(it.name).isNotEmpty() }
        .groupBy { normalizeItemName(it.name) }
        .values
        .map { group -> group.maxBy { it.createdAt } }
        .sortedByDescending { it.createdAt }
        .forEach { item ->
            val normalized = normalizeItemName(item.name)
            if (normalized !in ownedNormalized && normalized !in uncheckedNormalized && seen.add(normalized)) {
                val daysSince = ChronoUnit.DAYS.between(item.createdAt, now)
                if (daysSince >= PANTRY_REPURCHASE_SUGGESTION_DAYS) {
                    suggestions.add(
                        PantrySuggestionResDto(
                            name = item.name.trim(),
                            reason = repurchaseSuggestionReason(daysSince),
                            relatedRecipeId = null,
                        ),
                    )
                }
            }
        }

    return suggestions.take(limit)
}

private fun recipeSuggestionReason(sourceName: String?): String =
    if (!sourceName.isNullOrBlank()) {
        "${sourceName.trim()}에 필요해요"
    } else {
        "레시피에 필요해요"
    }

private fun repurchaseSuggestionReason(daysSince: Long): String =
    when {
        daysSince >= 60 -> "${daysSince / 30}달 전 구매 · 남았을까요?"
        daysSince >= 30 -> "지난달 구매 · 남았을까요?"
        else -> "${daysSince / 7}주 전 구매 · 남았을까요?"
    }
