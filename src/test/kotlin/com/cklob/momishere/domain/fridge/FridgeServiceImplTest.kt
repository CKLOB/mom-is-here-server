package com.cklob.momishere.domain.fridge

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.models.Dish
import com.cklob.momishere.global.ai.client.models.IngredientCandidate
import com.cklob.momishere.global.ai.client.models.RecipeResponse
import com.cklob.momishere.global.currentTxState
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.transactionalProxy
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import java.math.BigDecimal
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class FridgeServiceImplTest {
    private val calls = mutableListOf<Pair<String, TxState>>()
    private var onAnalyze: () -> List<IngredientCandidate>? = {
        listOf(
            IngredientCandidate("두부", BigDecimal("0.5"), "모", uncertain = true),
            IngredientCandidate("대파", null, null, uncertain = false),
        )
    }
    private var dishes = emptyList<Dish>()
    private var notFood: List<String>? = null
    private var language = MemberLanguage.KO
    private var saved = emptyList<FridgeScanIngredient>()

    private val transactionManager = InMemoryTransactionManager()
    private val service: FridgeService =
        transactionalProxy<FridgeService>(
            FridgeServiceImpl(
                fridgeScanRepository =
                    mock(FridgeScanRepository::class.java) {
                        if (it.method.name == "findById") {
                            Optional.of(FridgeScan(memberId = MEMBER_ID, id = 5L))
                        } else {
                            calls += "saveScan" to currentTxState()
                            FridgeScan(memberId = MEMBER_ID, recognitionFailed = it.getArgument<FridgeScan>(0).recognitionFailed, id = 5L)
                        }
                    },
                fridgeScanIngredientRepository =
                    mock(FridgeScanIngredientRepository::class.java) { invocation ->
                        when (invocation.method.name) {
                            "findAllByScanId" -> saved
                            "saveAll" -> {
                                calls += "saveIngredients" to currentTxState()
                                saved = invocation.getArgument(0)
                                saved
                            }
                            else -> null
                        }
                    },
                visionAnalyzer =
                    mock(IngredientVisionAnalyzer::class.java) {
                        calls += "ai" to currentTxState()
                        onAnalyze()
                    },
                familyRecipeService = mock(FamilyRecipeService::class.java),
                memberService =
                    mock(MemberService::class.java).apply {
                        given(findLanguage(MEMBER_ID)).willAnswer { language }
                    },
                aiServiceClient =
                    mock(AiServiceClient::class.java) {
                        calls += "ai" to currentTxState()
                        RecipeResponse(dishes = dishes, notFoodIngredients = notFood)
                    },
                transactionTemplate = TransactionTemplate(transactionManager),
            ),
            transactionManager,
        )

    @Test
    fun `스캔은 트랜잭션 없이 사진을 분석한 뒤 스캔과 재료를 쓰기 트랜잭션에서 저장한다`() {
        val result = service.createScan(MEMBER_ID, byteArrayOf(1))

        assertEquals(5L, result.id)
        assertEquals(listOf("두부", "대파"), result.ingredients)
        assertEquals(
            listOf("ai" to TxState.NONE, "saveScan" to TxState.WRITABLE, "saveIngredients" to TxState.WRITABLE),
            calls,
        )
    }

    @Test
    fun `사진 분석이 예외로 끝나면 스캔을 저장하지 않는다`() {
        onAnalyze = { error("AI down") }

        assertFailsWith<IllegalStateException> { service.createScan(MEMBER_ID, byteArrayOf(1)) }

        assertEquals(listOf("ai"), calls.map { it.first })
    }

    @Test
    fun `요리 추천은 트랜잭션 없이 AI를 부른다`() {
        service.recommend(MEMBER_ID, listOf("두부"))

        assertEquals(listOf("ai" to TxState.NONE), calls)
    }

    @Test
    fun `AI가 준 분량과 불확실 표시를 내려주고 사용자가 확인하면 불확실 표시만 푼다`() {
        val scan = service.createScan(MEMBER_ID, byteArrayOf(1))

        assertEquals(FridgeCandidateResDto("두부", BigDecimal("0.5"), "모", uncertain = true), scan.candidates.first())
        assertFalse(scan.recognitionFailed)

        val confirmed = service.updateScanIngredients(MEMBER_ID, 5L, listOf("두부", "계란"))

        assertEquals(
            listOf(FridgeCandidateResDto("두부", BigDecimal("0.5"), "모"), FridgeCandidateResDto("계란")),
            confirmed.candidates,
        )
    }

    @Test
    fun `인식 실패와 재료가 보이지 않는 사진을 구분한다`() {
        onAnalyze = { null }
        val failed = service.createScan(MEMBER_ID, byteArrayOf(1))
        onAnalyze = { emptyList() }
        val empty = service.createScan(MEMBER_ID, byteArrayOf(1))

        assertEquals(listOf(true, false), listOf(failed.recognitionFailed, empty.recognitionFailed))
        assertEquals(emptyList(), failed.ingredients + empty.ingredients)
    }

    @Test
    fun `최근에 추천한 요리는 띄어쓰기가 달라도 뺀다`() {
        dishes =
            listOf("김치 볶음밥", "두부 조림").map { Dish(it, Dish.Source.COMMON, emptyList(), emptyList(), listOf("볶는다")) }

        val result = service.recommend(MEMBER_ID, listOf("김치"), excludeTitles = listOf("김치볶음밥"))

        assertEquals(listOf("두부 조림"), result.map { it.title })
    }

    @Test
    fun `시간 조건이 있으면 시간을 넘기거나 시간을 모르는 요리를 뺀다`() {
        dishes = listOf(dish("계란말이", 10), dish("두부 조림", 15), dish("된장찌개", null))

        val result = service.recommend(MEMBER_ID, listOf("두부"), maxCookMinutes = 10)

        assertEquals(listOf("계란말이" to 10), result.map { it.title to it.cookMinutes })
    }

    @Test
    fun `AI가 시간 조건을 모르는 옛 버전이면 빈 목록이다`() {
        dishes = listOf(dish("계란말이", null), dish("두부 조림", null))

        assertEquals(emptyList(), service.recommend(MEMBER_ID, listOf("두부"), maxCookMinutes = 10))
    }

    @Test
    fun `시간 조건이 없으면 시간을 모르는 요리도 그대로 준다`() {
        dishes = listOf(dish("계란말이", 10), dish("된장찌개", null))

        val result = service.recommend(MEMBER_ID, listOf("두부"))

        assertEquals(listOf("계란말이" to 10, "된장찌개" to null), result.map { it.title to it.cookMinutes })
    }

    @Test
    fun `추천한 요리마다 쓴 재료와 안 쓴 재료를 이유와 함께 준다`() {
        dishes = listOf(dish("계란말이", 10).copy(usedIngredients = listOf("계란")))
        notFood = listOf("똥")

        val result = service.recommend(MEMBER_ID, listOf("계란", "두부", "똥")).single()

        assertEquals(listOf("계란"), result.usedIngredients)
        assertEquals(
            listOf(UnusedIngredientResDto("두부", UnusedReason.NOT_USED), UnusedIngredientResDto("똥", UnusedReason.NOT_FOOD)),
            result.unusedIngredients,
        )
    }

    @Test
    fun `적은 것이 모두 음식이 아니면 회원 언어로 다시 적어 달라는 422를 주고 아무것도 저장하지 않는다`() {
        notFood = listOf("똥", "ㅁㄴㅇ")

        val messages =
            MemberLanguage.entries.map {
                language = it
                assertFailsWith<ExpectedException> { service.recommend(MEMBER_ID, listOf("똥", "ㅁㄴㅇ", "똥")) }
                    .also { e -> assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.status) }
                    .message
            }

        assertEquals(
            listOf(
                "적은 것 중에 음식 재료가 없습니다. 집에 있는 음식 재료를 적어 주세요.",
                "None of these look like food ingredients. Please enter food you have at home.",
                "食材が見つかりませんでした。家にある食材を入力してください。",
            ),
            messages,
        )
        assertEquals(setOf("ai" to TxState.NONE), calls.toSet())
    }

    @Test
    fun `음식이 하나라도 있으면 맞는 요리가 없어도 빈 목록이다`() {
        notFood = listOf("똥")

        assertEquals(emptyList(), service.recommend(MEMBER_ID, listOf("똥", "두부")))
    }

    @Test
    fun `빈 재료 이름이나 너무 긴 이름이면 AI를 부르지 않고 400이다`() {
        listOf(
            { service.recommend(MEMBER_ID, listOf("두부", " ")) },
            { service.recommend(MEMBER_ID, listOf("두부"), excludeTitles = listOf("가".repeat(201))) },
        ).forEach {
            assertEquals(HttpStatus.BAD_REQUEST, assertFailsWith<ExpectedException> { it() }.status)
        }
        assertEquals(emptyList(), calls)
    }

    private fun dish(
        name: String,
        cookMinutes: Int?,
    ) = Dish(name, Dish.Source.COMMON, emptyList(), emptyList(), listOf("익힌다"), cookMinutes)

    private companion object {
        const val MEMBER_ID = 1L
    }
}
