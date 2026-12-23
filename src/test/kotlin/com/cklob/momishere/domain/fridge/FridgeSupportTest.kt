package com.cklob.momishere.domain.fridge

import com.cklob.momishere.domain.knowhow.family.ApprovalStatus
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeIngredientDto
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeKind
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeResDto
import com.cklob.momishere.global.ai.aiObjectMapper
import com.cklob.momishere.global.ai.client.models.Amount
import com.cklob.momishere.global.ai.client.models.Dish
import com.fasterxml.jackson.databind.JsonNode
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FridgeSupportTest {
    private fun recipe(
        id: Long,
        kind: FamilyRecipeKind = FamilyRecipeKind.RECIPE,
        title: String = "된장찌개",
        steps: List<String> = listOf("끓인다"),
        cookMinutes: Int? = null,
    ) = FamilyRecipeResDto(
        id = id,
        authorMemberId = 1,
        kind = kind,
        title = title,
        body = "",
        ingredients = listOf(FamilyRecipeIngredientDto("두부", "반 모")),
        steps = steps,
        status = ApprovalStatus.APPROVED,
        reviewedByMemberId = 2,
        createdAt = Instant.EPOCH,
        cookMinutes = cookMinutes,
    )

    @Test
    fun `확인한 재료와 조리법인 가족 레시피만 AI 요청에 담는다`() {
        val request =
            toAiRecipeRequest(
                listOf("두부", "대파"),
                listOf(recipe(1), recipe(2, kind = FamilyRecipeKind.TIP), recipe(3, steps = emptyList())),
            )

        assertEquals(listOf("두부", "대파"), request.ingredients.map { it.name })
        assertEquals(listOf("된장찌개"), request.familyRecipes?.map { it.title })
        assertEquals(
            listOf("두부"),
            request.familyRecipes!!
                .single()
                .ingredients
                .map { it.name },
        )
    }

    @Test
    fun `최대 조리 시간과 뺄 요리를 AI 요청에 담고 없으면 필드를 보내지 않는다`() {
        fun json(
            excludeTitles: List<String>,
            maxCookMinutes: Int?,
        ) = aiObjectMapper.valueToTree<JsonNode>(toAiRecipeRequest(listOf("두부"), emptyList(), excludeTitles, maxCookMinutes))

        val request = json(listOf("김치볶음밥"), 10)
        assertEquals(10, request["maxCookMinutes"].intValue())
        assertEquals(listOf("김치볶음밥"), request["excludeTitles"].map { it.textValue() })

        assertEquals(setOf("ingredients", "familyRecipes"), json(emptyList(), null).fieldNames().asSequence().toSet())
    }

    @Test
    fun `가족이 적은 조리 시간을 AI 요청에 담고 적지 않았으면 필드를 보내지 않는다`() {
        val request =
            aiObjectMapper.valueToTree<JsonNode>(
                toAiRecipeRequest(listOf("두부"), listOf(recipe(1, cookMinutes = 60), recipe(2))),
            )

        assertEquals(listOf(60, null), request["familyRecipes"].map { it["cookMinutes"]?.intValue() })
    }

    @Test
    fun `가족 요리에는 제목이 같은 가족 레시피 ID를 붙이고 일반 요리에는 붙이지 않는다`() {
        val dishes =
            listOf(
                Dish("된장찌개", Dish.Source.FAMILY, listOf(Amount("두부")), emptyList(), listOf("끓인다")),
                Dish("계란말이", Dish.Source.COMMON, listOf(Amount("계란")), listOf(Amount("대파")), listOf("만다")),
            )

        val result = toRecommendations(dishes, listOf(recipe(7)))

        assertEquals(RecipeSource.FAMILY, result[0].source)
        assertEquals(7L, result[0].familyRecipeId)
        assertEquals(RecipeSource.COMMON, result[1].source)
        assertNull(result[1].familyRecipeId)
        assertEquals(listOf("대파"), result[1].missingIngredients.map { it.name })
    }

    @Test
    fun `사진 앞부분으로 확장자를 고른다`() {
        assertEquals(".png", imageExtension(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0)))
        assertEquals(".webp", imageExtension("RIFF1234WEBPxxxx".toByteArray()))
        assertEquals(".jpg", imageExtension(byteArrayOf(0xFF.toByte(), 0xD8.toByte())))
    }
}
