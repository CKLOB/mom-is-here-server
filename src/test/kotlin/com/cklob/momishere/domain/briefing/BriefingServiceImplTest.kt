package com.cklob.momishere.domain.briefing

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.GetAiStyleReqDto
import com.cklob.momishere.domain.ai.toResDto
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.calendar.TodayResDto
import com.cklob.momishere.domain.calendar.WeatherForecast
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.models.BriefingResponse
import com.cklob.momishere.global.currentTxState
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.transactionalProxy
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import com.cklob.momishere.global.ai.client.models.BriefingItem as AiBriefingItem

class BriefingServiceImplTest {
    private val calls = mutableListOf<Pair<String, TxState>>()
    private val stored = mutableListOf<BriefingItem>()
    private var onAiCall: () -> Any? = {
        BriefingResponse(
            summary = "요약",
            items =
                listOf(
                    AiBriefingItem(
                        id = "umbrella",
                        kind = AiBriefingItem.Kind.OUTING,
                        title = "우산 챙기기",
                        reason = "비가 와요",
                        priority = AiBriefingItem.Priority._1,
                        source = AiBriefingItem.Source.AI,
                    ),
                ),
        )
    }

    private val repository =
        mock(BriefingItemRepository::class.java) { invocation ->
            calls += invocation.method.name to currentTxState()
            when (invocation.method.name) {
                "findAllByMemberIdAndBriefingDate" -> stored.toList()
                "saveAll" -> invocation.getArgument<List<BriefingItem>>(0).map { it.withId(1L) }.also { stored += it }
                else -> null
            }
        }
    private val calendarService =
        mock(CalendarService::class.java) {
            calls += "weather" to currentTxState()
            TodayResDto(calendarIntegrated = false, events = emptyList(), weather = WeatherForecast("11", "비", 4.0))
        }
    private val aiServiceClient =
        mock(AiServiceClient::class.java) {
            calls += "ai" to currentTxState()
            onAiCall()
        }
    private val transactionManager = InMemoryTransactionManager()
    private val service: BriefingService =
        transactionalProxy<BriefingService>(
            BriefingServiceImpl(
                briefingItemRepository = repository,
                routineService = mock(RoutineService::class.java),
                calendarService = calendarService,
                aiStyleService =
                    mock(AiStyleService::class.java).apply {
                        given(get(GetAiStyleReqDto(MEMBER_ID))).willReturn(AiStyle.DEFAULT.toResDto())
                    },
                memberService =
                    mock(MemberService::class.java).apply {
                        given(findLanguage(MEMBER_ID)).willReturn(MemberLanguage.KO)
                    },
                aiServiceClient = aiServiceClient,
                transactionTemplate = TransactionTemplate(transactionManager),
            ),
            transactionManager,
        )

    @Test
    fun `날씨와 AI는 트랜잭션 없이 부르고 잠금·재조회·저장만 쓰기 트랜잭션에서 한다`() {
        val result = service.getTodayBriefing(MEMBER_ID)

        assertEquals(listOf("우산 챙기기"), result.map { it.title })
        assertEquals(
            listOf(
                "findAllByMemberIdAndBriefingDate" to TxState.NONE,
                "weather" to TxState.NONE,
                "ai" to TxState.NONE,
                "lockByMemberId" to TxState.WRITABLE,
                "findAllByMemberIdAndBriefingDate" to TxState.WRITABLE,
                "saveAll" to TxState.WRITABLE,
            ),
            calls,
        )
    }

    @Test
    fun `AI를 기다리는 동안 다른 요청이 저장했으면 새로 저장하지 않고 그 브리핑을 돌려준다`() {
        val generate = onAiCall
        onAiCall = {
            stored += item(title = "먼저 저장된 항목")
            generate()
        }

        val result = service.getTodayBriefing(MEMBER_ID)

        assertEquals(listOf("먼저 저장된 항목"), result.map { it.title })
        assertEquals(0, calls.count { it.first == "saveAll" })
    }

    @Test
    fun `이미 브리핑이 있으면 AI를 부르지 않는다`() {
        stored += item(title = "기존 항목")

        assertEquals(listOf("기존 항목"), service.getTodayBriefing(MEMBER_ID).map { it.title })
        assertEquals(listOf("findAllByMemberIdAndBriefingDate"), calls.map { it.first })
    }

    @Test
    fun `AI가 실패하면 규칙 결과를 저장한다`() {
        onAiCall = { throw ExpectedException("AI 오류", HttpStatus.SERVICE_UNAVAILABLE) }

        assertEquals(listOf(BriefingSourceType.WEATHER), service.getTodayBriefing(MEMBER_ID).map { it.sourceType })
        assertEquals("saveAll" to TxState.WRITABLE, calls.last())
    }

    private fun item(title: String) =
        BriefingItem(
            memberId = MEMBER_ID,
            briefingDate = LocalDate.now(),
            sourceType = BriefingSourceType.AI,
            sourceId = null,
            title = title,
            reason = "이유",
            priority = BriefingPriority.HIGH,
            id = 9L,
        )

    private fun BriefingItem.withId(id: Long) =
        BriefingItem(
            memberId = memberId,
            briefingDate = briefingDate,
            sourceType = sourceType,
            sourceId = sourceId,
            title = title,
            reason = reason,
            priority = priority,
            id = id,
        )

    private companion object {
        const val MEMBER_ID = 1L
    }
}
