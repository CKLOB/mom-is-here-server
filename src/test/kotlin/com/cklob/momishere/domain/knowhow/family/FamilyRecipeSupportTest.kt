package com.cklob.momishere.domain.knowhow.family

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FamilyRecipeSupportTest {
    @Test
    fun `연결된 가족은 대기 중인 레시피를 승인할 수 있다`() {
        requireReviewable(reviewerId = 2, authorId = 1, connectedIds = listOf(1), status = ApprovalStatus.PENDING)
    }

    @Test
    fun `작성자 본인은 승인할 수 없다`() {
        val e =
            assertFailsWith<ExpectedException> {
                requireReviewable(reviewerId = 1, authorId = 1, connectedIds = emptyList(), status = ApprovalStatus.PENDING)
            }
        assertEquals(HttpStatus.FORBIDDEN, e.status)
    }

    @Test
    fun `연결되지 않은 사람에게는 레시피가 없는 것처럼 보인다`() {
        val e =
            assertFailsWith<ExpectedException> {
                requireReviewable(reviewerId = 3, authorId = 1, connectedIds = listOf(5), status = ApprovalStatus.PENDING)
            }
        assertEquals(HttpStatus.NOT_FOUND, e.status)
    }

    @Test
    fun `이미 처리된 레시피는 다시 승인할 수 없다`() {
        val e =
            assertFailsWith<ExpectedException> {
                requireReviewable(reviewerId = 2, authorId = 1, connectedIds = listOf(1), status = ApprovalStatus.APPROVED)
            }
        assertEquals(HttpStatus.CONFLICT, e.status)
    }

    @Test
    fun `레시피는 재료와 조리 단계가 있어야 한다`() {
        assertNull(invalidContentReason(FamilyRecipeKind.RECIPE, body = "", ingredientCount = 1, stepCount = 1))
        assertEquals(
            "레시피는 재료가 1개 이상이어야 합니다.",
            invalidContentReason(FamilyRecipeKind.RECIPE, body = "", ingredientCount = 0, stepCount = 1),
        )
        assertEquals(
            "레시피는 조리 단계가 1개 이상이어야 합니다.",
            invalidContentReason(FamilyRecipeKind.RECIPE, body = "", ingredientCount = 1, stepCount = 0),
        )
    }

    @Test
    fun `팁은 본문이 있어야 한다`() {
        assertNull(invalidContentReason(FamilyRecipeKind.TIP, body = "니트는 눕혀 말린다", ingredientCount = 0, stepCount = 0))
        assertEquals("팁은 본문이 있어야 합니다.", invalidContentReason(FamilyRecipeKind.TIP, body = " ", ingredientCount = 0, stepCount = 0))
    }

    @Test
    fun `키워드는 제목, 본문, 재료 이름에서 찾는다`() {
        val recipe = recipe(id = 1, title = "엄마표 된장국", body = "멸치 육수", ingredients = listOf("두부"))

        assertTrue(matchesKeyword(recipe, null))
        assertTrue(matchesKeyword(recipe, "된장"))
        assertTrue(matchesKeyword(recipe, "멸치"))
        assertTrue(matchesKeyword(recipe, "두부"))
        assertFalse(matchesKeyword(recipe, "김치"))
    }

    @Test
    fun `보유 재료가 많이 들어간 레시피부터, 하나도 없으면 뺀다`() {
        val tofuOnly = recipe(id = 1, ingredients = listOf("두부", "된장"))
        val tofuAndLeek = recipe(id = 2, ingredients = listOf("두부 반 모", "대파"))
        val unrelated = recipe(id = 3, ingredients = listOf("김치"))

        val ranked = rankByIngredientMatch(listOf(tofuOnly, tofuAndLeek, unrelated), listOf("두부", "대파", " "))

        assertEquals(listOf(2L, 1L), ranked.map { it.id })
    }

    private fun recipe(
        id: Long,
        title: String = "레시피",
        body: String = "",
        ingredients: List<String>,
    ) = FamilyRecipeResDto(
        id = id,
        authorMemberId = 1,
        kind = FamilyRecipeKind.RECIPE,
        title = title,
        body = body,
        ingredients = ingredients.map { FamilyRecipeIngredientDto(name = it) },
        steps = listOf("끓인다"),
        status = ApprovalStatus.APPROVED,
        reviewedByMemberId = 2,
        createdAt = Instant.EPOCH,
    )
}
