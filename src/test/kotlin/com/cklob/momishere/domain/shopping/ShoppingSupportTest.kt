package com.cklob.momishere.domain.shopping

import kotlin.test.Test
import kotlin.test.assertEquals

class ShoppingSupportTest {
    @Test
    fun `보유하지 않은 재료만 남긴다`() {
        val missing = missingIngredients(listOf("계란", "대파", "두부"), ownedNames = listOf("대파"))

        assertEquals(listOf("계란", "두부"), missing)
    }

    @Test
    fun `대소문자와 앞뒤 공백이 달라도 같은 재료로 본다`() {
        val missing = missingIngredients(listOf(" Milk ", "milk"), ownedNames = listOf("MILK"))

        assertEquals(emptyList(), missing)
    }

    @Test
    fun `재료 목록 자체의 중복은 처음 표기만 남긴다`() {
        val missing = missingIngredients(listOf("계란", "계란", "Egg"), ownedNames = emptyList())

        assertEquals(listOf("계란", "Egg"), missing)
    }

    @Test
    fun `빈 문자열 재료는 뺀다`() {
        val missing = missingIngredients(listOf("  ", "소금"), ownedNames = emptyList())

        assertEquals(listOf("소금"), missing)
    }

    @Test
    fun `보유 물품이 없으면 전부 부족한 재료다`() {
        val missing = missingIngredients(listOf("계란", "대파"), ownedNames = emptyList())

        assertEquals(listOf("계란", "대파"), missing)
    }

    @Test
    fun `상품 검색 링크는 이름을 URL 인코딩해 포함한다`() {
        assertEquals("https://search.shopping.naver.com/search/all?query=%EB%8C%80%ED%8C%8C", productSearchUrl("대파"))
    }
}
