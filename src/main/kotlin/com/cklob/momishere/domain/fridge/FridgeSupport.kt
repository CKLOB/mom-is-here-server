package com.cklob.momishere.domain.fridge

/** 보유 재료 중 이 레시피 글(제목+본문)에 실제로 나오는 것만 추천 근거로 남긴다. */
fun matchedIngredients(
    ingredients: List<String>,
    title: String,
    body: String,
): List<String> {
    val haystack = "$title $body".lowercase()
    return ingredients.filter { it.isNotBlank() && haystack.contains(it.trim().lowercase()) }
}
