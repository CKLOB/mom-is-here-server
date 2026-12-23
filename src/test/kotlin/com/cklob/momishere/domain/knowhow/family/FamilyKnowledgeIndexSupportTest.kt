package com.cklob.momishere.domain.knowhow.family

import com.cklob.momishere.global.ai.client.models.AppKnowledgeSchemasFamilyRecipe
import com.cklob.momishere.global.ai.client.models.FamilyTip
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class FamilyKnowledgeIndexSupportTest {
    @Test
    fun `PARENT 연결이면 부모 쪽 회원이 familyId다`() {
        assertEquals(7, indexFamilyIdOf(parentMemberId = 7))
    }

    @Test
    fun `PARENT 연결이 아니면 색인하지 않는다`() {
        assertNull(indexFamilyIdOf(parentMemberId = null))
    }

    @Test
    fun `팁은 제목과 본문만 보낸다`() {
        val item = toIndexItem(FamilyRecipe(1, FamilyRecipeKind.TIP, "수건 냄새", "식초를 넣는다"), emptyList(), emptyList())
        assertIs<FamilyTip>(item)
        assertEquals("식초를 넣는다", item.content)
    }

    @Test
    fun `레시피는 재료와 단계를 순서대로 보내고 설명이 없으면 제목을 내용으로 쓴다`() {
        val recipe = FamilyRecipe(1, FamilyRecipeKind.RECIPE, "된장찌개", "", id = 5)
        val item =
            toIndexItem(
                recipe,
                listOf(FamilyRecipeIngredient(5, "된장", "1큰술"), FamilyRecipeIngredient(5, "두부")),
                listOf(FamilyRecipeStep(5, 2, "끓인다"), FamilyRecipeStep(5, 1, "손질한다")),
            )
        assertIs<AppKnowledgeSchemasFamilyRecipe>(item)
        assertEquals("된장찌개", item.content)
        assertEquals(listOf("된장" to "1큰술", "두부" to null), item.ingredients.map { it.name to it.amount })
        assertEquals(listOf("손질한다", "끓인다"), item.steps)
    }

    @Test
    fun `조리 시간은 내용 앞에 적고 AI가 받는 길이를 넘지 않는다`() {
        fun contentOf(body: String) =
            assertIs<AppKnowledgeSchemasFamilyRecipe>(
                toIndexItem(FamilyRecipe(1, FamilyRecipeKind.RECIPE, "된장찌개", body, cookMinutes = 20), emptyList(), emptyList()),
            ).content

        assertEquals("조리 시간 20분\n된장찌개", contentOf(""))
        assertEquals(5000, contentOf("가".repeat(5000)).length)
    }

    @Test
    fun `재시도 간격은 두 배씩 늘고 1시간을 넘지 않는다`() {
        assertEquals(Duration.ofSeconds(60), indexRetryDelay(1))
        assertEquals(Duration.ofSeconds(120), indexRetryDelay(2))
        assertEquals(Duration.ofHours(1), indexRetryDelay(50))
    }
}
