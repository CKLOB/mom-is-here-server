package com.cklob.momishere.domain.shopping

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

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
