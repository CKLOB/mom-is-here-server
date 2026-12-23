package com.cklob.momishere.domain.shopping

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals

class ShoppingSupportTest {
    private val now = Instant.parse("2026-12-18T00:00:00Z")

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

    @Test
    fun `이름으로 생활용품을 가려내고 나머지는 식재료로 본다`() {
        listOf("휴지 30롤", "주방 세제", "Toilet Paper", "ゴミ袋").forEach {
            assertEquals(ItemCategory.HOUSEHOLD, guessItemCategory(it), it)
        }
        listOf("우유", "프린스 멜론", "수제비", "sponge cake").forEach {
            assertEquals(ItemCategory.FOOD, guessItemCategory(it), it)
        }
    }

    @Test
    fun `정한 분류가 먼저고 레시피에서 담은 항목은 식재료다`() {
        assertEquals(ItemCategory.HOUSEHOLD, ShoppingItem(1L, "우유", category = ItemCategory.HOUSEHOLD).resolvedCategory())
        assertEquals(ItemCategory.FOOD, ShoppingItem(1L, "호일 구이 고구마", source = ItemSource.RECIPE).resolvedCategory())
    }

    @Test
    fun `레시피 미구매 항목을 최신순으로 추천하고 보유 확인된 재료는 뺀다`() {
        val shoppingItems =
            listOf(
                ShoppingItem(
                    memberId = 1L,
                    name = "김치",
                    source = ItemSource.RECIPE,
                    sourceName = "김치찌개",
                    createdAt = now.minus(2, ChronoUnit.DAYS),
                ),
                ShoppingItem(
                    memberId = 1L,
                    name = "두부",
                    source = ItemSource.RECIPE,
                    sourceName = "된장찌개",
                    createdAt = now.minus(1, ChronoUnit.DAYS),
                ),
                ShoppingItem(
                    memberId = 1L,
                    name = " 대파 ",
                    source = ItemSource.RECIPE,
                    sourceName = "김치찌개",
                    createdAt = now,
                ),
            )
        val ownedItems = listOf(OwnedItem(memberId = 1L, name = "대파", confirmedAt = now))

        val suggestions = buildPantrySuggestions(shoppingItems, ownedItems, now)

        assertEquals(
            listOf(
                PantrySuggestionResDto(name = "두부", reason = "된장찌개에 필요해요", relatedRecipeId = null),
                PantrySuggestionResDto(name = "김치", reason = "김치찌개에 필요해요", relatedRecipeId = null),
            ),
            suggestions,
        )
    }

    @Test
    fun `과거 구매 완료 항목은 14일 이상 지난 것만 재확인 후보로 올린다`() {
        val shoppingItems =
            listOf(
                ShoppingItem(
                    memberId = 1L,
                    name = "우유",
                    checked = true,
                    createdAt = now.minus(13, ChronoUnit.DAYS),
                ),
                ShoppingItem(
                    memberId = 1L,
                    name = "계란",
                    checked = true,
                    createdAt = now.minus(14, ChronoUnit.DAYS),
                ),
                ShoppingItem(
                    memberId = 1L,
                    name = "참기름",
                    checked = true,
                    createdAt = now.minus(35, ChronoUnit.DAYS),
                ),
                ShoppingItem(
                    memberId = 1L,
                    name = "고춧가루",
                    checked = true,
                    createdAt = now.minus(70, ChronoUnit.DAYS),
                ),
            )

        val suggestions = buildPantrySuggestions(shoppingItems, emptyList(), now)

        assertEquals(
            listOf(
                PantrySuggestionResDto(name = "계란", reason = "2주 전 구매 · 남았을까요?", relatedRecipeId = null),
                PantrySuggestionResDto(name = "참기름", reason = "지난달 구매 · 남았을까요?", relatedRecipeId = null),
                PantrySuggestionResDto(name = "고춧가루", reason = "2달 전 구매 · 남았을까요?", relatedRecipeId = null),
            ),
            suggestions,
        )
    }

    @Test
    fun `같은 재료를 최근에 다시 구매했으면 오래된 구매 이력으로 제안하지 않는다`() {
        val shoppingItems =
            listOf(
                ShoppingItem(
                    memberId = 1L,
                    name = "계란",
                    checked = true,
                    createdAt = now.minus(40, ChronoUnit.DAYS),
                ),
                ShoppingItem(
                    memberId = 1L,
                    name = "계란",
                    checked = true,
                    createdAt = now.minus(3, ChronoUnit.DAYS),
                ),
            )

        val suggestions = buildPantrySuggestions(shoppingItems, emptyList(), now)

        assertEquals(emptyList(), suggestions)
    }

    @Test
    fun `이미 미구매 수동 항목에 담긴 재료는 과거 구매 재확인 후보에서 뺀다`() {
        val shoppingItems =
            listOf(
                ShoppingItem(
                    memberId = 1L,
                    name = "참기름",
                    checked = true,
                    createdAt = now.minus(35, ChronoUnit.DAYS),
                ),
                ShoppingItem(
                    memberId = 1L,
                    name = "참기름",
                    checked = false,
                    source = ItemSource.MANUAL,
                    createdAt = now,
                ),
            )

        val suggestions = buildPantrySuggestions(shoppingItems, emptyList(), now)

        assertEquals(emptyList(), suggestions)
    }

    @Test
    fun `레시피 항목과 과거 구매 항목에 같은 재료가 있으면 레시피 항목만 남기고 최대 개수를 넘기지 않는다`() {
        val shoppingItems =
            listOf(
                ShoppingItem(
                    memberId = 1L,
                    name = "김치",
                    checked = false,
                    source = ItemSource.RECIPE,
                    sourceName = "김치찌개",
                    createdAt = now.minus(1, ChronoUnit.DAYS),
                ),
                ShoppingItem(
                    memberId = 1L,
                    name = "김치",
                    checked = true,
                    createdAt = now.minus(35, ChronoUnit.DAYS),
                ),
                ShoppingItem(
                    memberId = 1L,
                    name = "참기름",
                    checked = true,
                    createdAt = now.minus(35, ChronoUnit.DAYS),
                ),
                ShoppingItem(
                    memberId = 1L,
                    name = "고춧가루",
                    checked = true,
                    createdAt = now.minus(40, ChronoUnit.DAYS),
                ),
            )

        val suggestions = buildPantrySuggestions(shoppingItems, emptyList(), now, limit = 2)

        assertEquals(
            listOf(
                PantrySuggestionResDto(name = "김치", reason = "김치찌개에 필요해요", relatedRecipeId = null),
                PantrySuggestionResDto(name = "참기름", reason = "지난달 구매 · 남았을까요?", relatedRecipeId = null),
            ),
            suggestions,
        )
    }

    @Test
    fun `구매 간격이 셋 이상이고 고를 때만 다시 살 때를 계산한다`() {
        val candidates = findCandidates(bought("휴지", 40, 30, 20, 10) + bought("세제", 30, 20, 10) + bought("비누", 90, 88, 50, 10))

        assertEquals(listOf(RepurchaseCandidate(4L, "휴지", purchaseCount = 4, cycleDays = 10, daysSincePurchase = 10)), candidates)
    }

    @Test
    fun `간격만큼 지나지 않았거나 세 배가 넘게 지나면 제안하지 않는다`() {
        assertEquals(emptyList(), findCandidates(bought("휴지", 39, 29, 19, 9)))
        assertEquals(1, findCandidates(bought("휴지", 60, 50, 40, 30)).size)
        assertEquals(emptyList(), findCandidates(bought("휴지", 61, 51, 41, 31)))
    }

    @Test
    fun `같은 날 산 것은 한 번으로 세고 근거가 많은 물품을 먼저 낸다`() {
        val candidates = findCandidates(bought("세제", 42, 32, 22, 12, 12) + bought(" 휴지", 50, 40, 30, 20, 10))

        assertEquals(listOf("휴지" to 5, "세제" to 4), candidates.map { it.name to it.purchaseCount })
    }

    @Test
    fun `간격이 짧아도 답한 뒤 일주일은 다시 제안하지 않는다`() {
        val purchases = bought("우유", 21, 17, 13, 9).onEach { it.repurchaseAnsweredOn = today.minusDays(6) }
        assertEquals(emptyList(), findCandidates(purchases))

        purchases.forEach { it.repurchaseAnsweredOn = today.minusDays(7) }
        assertEquals(1, findCandidates(purchases).size)
    }

    private val today = LocalDate.of(2026, 12, 18)

    private fun findCandidates(purchases: List<Purchase>) = findRepurchaseCandidates(purchases, emptyList(), today, ZoneOffset.UTC)

    private fun bought(
        name: String,
        vararg daysAgo: Long,
    ) = daysAgo.mapIndexed { index, days ->
        Purchase(1L, null, null, name, null, ItemCategory.HOUSEHOLD, now.minus(days, ChronoUnit.DAYS), id = index + 1L)
    }
}
