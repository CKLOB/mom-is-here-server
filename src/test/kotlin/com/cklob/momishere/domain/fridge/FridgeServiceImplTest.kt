package com.cklob.momishere.domain.fridge

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.models.RecipeResponse
import com.cklob.momishere.global.currentTxState
import com.cklob.momishere.global.transactionalProxy
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.springframework.transaction.support.TransactionTemplate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class FridgeServiceImplTest {
    private val calls = mutableListOf<Pair<String, TxState>>()
    private var onAnalyze: () -> List<String> = { listOf("두부", "대파") }

    private val transactionManager = InMemoryTransactionManager()
    private val service: FridgeService =
        transactionalProxy<FridgeService>(
            FridgeServiceImpl(
                fridgeScanRepository =
                    mock(FridgeScanRepository::class.java) {
                        calls += "saveScan" to currentTxState()
                        FridgeScan(memberId = MEMBER_ID, id = 5L)
                    },
                fridgeScanIngredientRepository =
                    mock(FridgeScanIngredientRepository::class.java) { invocation ->
                        calls += "saveIngredients" to currentTxState()
                        invocation.getArgument<Any>(0)
                    },
                visionAnalyzer =
                    mock(IngredientVisionAnalyzer::class.java) {
                        calls += "ai" to currentTxState()
                        onAnalyze()
                    },
                familyRecipeService = mock(FamilyRecipeService::class.java),
                memberService =
                    mock(MemberService::class.java).apply {
                        given(findLanguage(MEMBER_ID)).willReturn(MemberLanguage.KO)
                    },
                aiServiceClient =
                    mock(AiServiceClient::class.java) {
                        calls += "ai" to currentTxState()
                        RecipeResponse(dishes = emptyList())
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

    private companion object {
        const val MEMBER_ID = 1L
    }
}
