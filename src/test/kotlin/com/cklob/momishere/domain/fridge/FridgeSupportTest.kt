package com.cklob.momishere.domain.fridge

import kotlin.test.Test
import kotlin.test.assertEquals

class FridgeSupportTest {
    @Test
    fun `제목이나 본문에 나오는 재료만 근거로 남긴다`() {
        val matched =
            matchedIngredients(
                ingredients = listOf("두부", "대파", "설탕"),
                title = "두부 된장국",
                body = "두부와 대파를 넣고 끓인다.",
            )

        assertEquals(listOf("두부", "대파"), matched)
    }

    @Test
    fun `대소문자와 앞뒤 공백은 무시한다`() {
        val matched = matchedIngredients(ingredients = listOf(" Tofu "), title = "tofu stew", body = "")

        assertEquals(listOf(" Tofu "), matched)
    }

    @Test
    fun `아무 재료도 나오지 않으면 빈 목록이다`() {
        val matched = matchedIngredients(ingredients = listOf("당근"), title = "두부 된장국", body = "두부와 대파")

        assertEquals(emptyList(), matched)
    }

    @Test
    fun `빈 문자열 재료는 근거에서 뺀다`() {
        val matched = matchedIngredients(ingredients = listOf("  ", "두부"), title = "두부 된장국", body = "")

        assertEquals(listOf("두부"), matched)
    }
}
