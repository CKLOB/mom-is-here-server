package com.cklob.momishere.domain.shopping

import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals

class ShoppingServiceImplTest {
    private val shoppingItemRepository = mock(ShoppingItemRepository::class.java)
    private val ownedItemRepository = mock(OwnedItemRepository::class.java)
    private val now = Instant.parse("2026-12-18T00:00:00Z")
    private val service =
        ShoppingServiceImpl(
            shoppingItemRepository = shoppingItemRepository,
            ownedItemRepository = ownedItemRepository,
            purchaseRepository = mock(PurchaseRepository::class.java),
            clock = Clock.fixed(now, ZoneOffset.UTC),
        )

    @Test
    fun `장보기 목록과 보유 물품을 기준으로 보유 확인 후보를 내려준다`() {
        val memberId = 1L
        given(shoppingItemRepository.findAllByMemberId(memberId)).willReturn(
            listOf(
                ShoppingItem(
                    id = 1L,
                    memberId = memberId,
                    name = "김치",
                    checked = false,
                    source = ItemSource.RECIPE,
                    sourceName = "김치찌개",
                    createdAt = now.minus(1, ChronoUnit.DAYS),
                ),
                ShoppingItem(
                    id = 2L,
                    memberId = memberId,
                    name = "두부",
                    checked = false,
                    source = ItemSource.RECIPE,
                    sourceName = "김치찌개",
                    createdAt = now.minus(1, ChronoUnit.DAYS),
                ),
                ShoppingItem(
                    id = 3L,
                    memberId = memberId,
                    name = "참기름",
                    checked = true,
                    createdAt = now.minus(32, ChronoUnit.DAYS),
                ),
            ),
        )
        given(ownedItemRepository.findAllByMemberId(memberId)).willReturn(
            listOf(
                OwnedItem(id = 10L, memberId = memberId, name = "두부", confirmedAt = now),
            ),
        )

        val result = service.listPantrySuggestions(memberId)

        assertEquals(
            listOf(
                PantrySuggestionResDto(name = "김치", reason = "김치찌개에 필요해요", relatedRecipeId = null),
                PantrySuggestionResDto(name = "참기름", reason = "지난달 구매 · 남았을까요?", relatedRecipeId = null),
            ),
            result,
        )
    }
}
