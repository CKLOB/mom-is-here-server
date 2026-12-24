package com.cklob.momishere.domain.ai.context

import com.cklob.momishere.domain.ai.call.AiCallMemo
import com.cklob.momishere.domain.ai.call.CallMemoService
import com.cklob.momishere.domain.ai.context.RecordTopic.BILL
import com.cklob.momishere.domain.ai.context.RecordTopic.RECEIVED_POST
import com.cklob.momishere.domain.ai.memory.MemoryService
import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.calendar.CalendarEventSource
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.calendar.UpcomingEventsResDto
import com.cklob.momishere.domain.calendar.WeatherForecast
import com.cklob.momishere.domain.knowhow.family.ApprovalStatus
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeKind
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeResDto
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.domain.pattern.CycleSource
import com.cklob.momishere.domain.routine.RoutineCategory
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.domain.shopping.OwnedItem
import com.cklob.momishere.domain.shopping.PurchaseResDto
import com.cklob.momishere.domain.shopping.ShoppingItem
import com.cklob.momishere.domain.shopping.ShoppingService
import com.cklob.momishere.domain.shopping.toResDto
import com.cklob.momishere.global.ai.client.models.LifeCompletion
import com.cklob.momishere.global.ai.client.models.LifeContext
import com.cklob.momishere.global.ai.client.models.LifeLookup
import com.cklob.momishere.global.ai.client.models.LifePurchase
import com.cklob.momishere.global.ai.client.models.LifeRecords
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LifeContextServiceTest {
    private val calendarService = mock(CalendarService::class.java)
    private val routineService = mock(RoutineService::class.java)
    private val shoppingService = mock(ShoppingService::class.java)
    private val familyRecipeService = mock(FamilyRecipeService::class.java)
    private val callMemoService = mock(CallMemoService::class.java)
    private val memoryService = mock(MemoryService::class.java)

    // UTC로는 22일이지만 한국은 23일이다.
    private val now = Instant.parse("2026-12-22T16:00:00Z")
    private val lifeRecordService = mock(LifeRecordService::class.java)
    private val service = service(recordsEnabled = false)

    private fun service(recordsEnabled: Boolean) =
        LifeContextService(
            calendarService = calendarService,
            routineService = routineService,
            shoppingService = shoppingService,
            familyRecipeService = familyRecipeService,
            callMemoService = callMemoService,
            memoryService = memoryService,
            lifeRecordService = lifeRecordService,
            recordsProperties = AiRecordsProperties(recordsEnabled),
            clock = Clock.fixed(now, ZoneOffset.UTC),
        )

    @Test
    fun `기억한 것은 있을 때만 넣고 있으면 개인 정보로 본다`() {
        assertNull(service.build(1L, null).memories)

        given(memoryService.listForAi(1L)).willReturn(listOf("사는 집: 원룸"))
        val life = service.build(1L, null)

        assertEquals(listOf("사는 집: 원룸"), life.memories)
        assertTrue(LifeContext(memories = life.memories).isPersonal())
    }

    @Test
    fun `한국 날짜로 할 일을 급한 것부터 넣고 산 물건은 뺀다`() {
        val event = CalendarEventResDto(id = 1L, title = "치과\n예약", startAt = now, endAt = now.plusSeconds(3600))
        given(calendarService.getUpcomingEvents(1L, UPCOMING_DAYS)).willReturn(
            UpcomingEventsResDto(true, listOf(event.copy(id = 2L, title = "은행", completedAt = now), event)),
        )
        given(calendarService.getWeather(1L)).willReturn(WeatherForecast("11B10101", "흐림", 3.5))
        given(routineService.listRoutines(1L)).willReturn(
            listOf(
                routine("청소", nextDueAt = Instant.parse("2026-12-30T00:00:00Z"), lastCompletedAt = now),
                routine("언젠가", nextDueAt = null),
                routine("빨래", nextDueAt = Instant.parse("2026-12-22T14:59:00Z")),
            ),
        )
        given(shoppingService.listItems(1L)).willReturn(listOf(item("우유", "2개"), item("두부", null, checked = true)))
        given(shoppingService.listOwnedItems(1L)).willReturn(
            listOf(
                OwnedItem(memberId = 1L, name = "김치", id = 1L).toResDto(),
                OwnedItem(memberId = 1L, name = "계란", expiresOn = LocalDate.of(2026, 12, 25), id = 2L).toResDto(),
            ),
        )
        given(familyRecipeService.findTitlesForAi(1L)).willReturn(listOf("김밥", "김밥", " "))
        given(callMemoService.findRecent(1L, 7L)).willReturn(listOf(callMemo()))

        val life = service.build(1L, 7L)

        assertEquals(true, life.calendarConnected)
        assertEquals("치과 예약" to "2026-12-23T01:00+09:00", life.events?.single()?.let { it.title to it.start.toString() })
        assertEquals(listOf("빨래", "청소", "언젠가"), life.tasks?.map { it.title })
        assertEquals(LocalDate.of(2026, 12, 22), life.tasks?.first()?.dueOn)
        assertEquals(listOf(false, true, false), life.tasks?.map { it.doneToday })
        assertEquals(listOf("우유 2개"), life.shopping)
        assertEquals(listOf("계란", "김치"), life.pantry?.map { it.name })
        assertEquals(listOf("김밥"), life.recipes)
        assertEquals("흐림", life.weather?.summary)
        assertEquals(LocalDate.of(2026, 12, 23), life.recentCalls?.single()?.calledOn)
        assertTrue(life.isPersonal())
    }

    @Test
    fun `지난 통화 요약을 넣으면 그 요약의 근거도 이번 대화의 근거로 알린다`() {
        given(callMemoService.findRecent(1L, null)).willReturn(listOf(callMemo(70L, 71L), callMemo(71L, 72L)))
        val familyItemIds = mutableSetOf(9L)

        assertEquals(2, service.build(1L, null, familyItemIds = familyItemIds).recentCalls?.size)
        assertEquals(setOf(9L, 70L, 71L, 72L), familyItemIds)

        // 근거를 확인하지 못하면 요약 없이 대화한다.
        given(callMemoService.findRecent(2L, null)).willThrow(IllegalStateException("down"))
        assertNull(service.build(2L, null).recentCalls)
    }

    @Test
    fun `연동하지 않아도 직접 적은 일정을 쓰면 일정을 넣고 연동이 꺼졌다고 알리지 않는다`() {
        val event = CalendarEventResDto(id = 1L, title = "치과", startAt = now, endAt = now, source = CalendarEventSource.MANUAL)
        given(calendarService.getUpcomingEvents(1L, UPCOMING_DAYS))
            .willReturn(UpcomingEventsResDto(null, listOf(event)), UpcomingEventsResDto(null, emptyList()))

        val life = service.build(1L, null)
        assertNull(life.calendarConnected)
        assertEquals(listOf("치과"), life.events?.map { it.title })
        assertTrue(life.isPersonal())

        // 적은 일정이 없으면 볼 수 없는 것이 아니라 없는 것이다.
        val empty = service.build(1L, null)
        assertNull(empty.calendarConnected)
        assertEquals(emptyList(), empty.events)
    }

    @Test
    fun `실패한 부분만 비우고 캘린더가 꺼져 있으면 꺼졌다고만 알린다`() {
        given(calendarService.getUpcomingEvents(1L, UPCOMING_DAYS)).willReturn(UpcomingEventsResDto(false, emptyList()))
        given(calendarService.getWeather(1L)).willThrow(IllegalStateException("down"))
        given(routineService.listRoutines(1L)).willThrow(IllegalStateException("down"))
        given(shoppingService.listItems(1L)).willReturn(emptyList())

        val life = service.build(1L, 7L)

        assertEquals(false, life.calendarConnected)
        assertNull(life.events)
        assertNull(life.tasks)
        assertNull(life.weather)
        assertNull(life.recentCalls)
        assertEquals(emptyList(), life.shopping)
        assertFalse(life.isPersonal())
        assertFalse(LifeContext(weather = WeatherForecast("1", "맑음", 1.0).toLifeWeather()).isPersonal())
    }

    @Test
    fun `기록을 묻는 질문에만 더 찾고 못 찾으면 물어본 쪽만 비었다고 알린다`() {
        given(routineService.listRoutines(1L)).willReturn(listOf(routine("욕실 청소", null, Instant.parse("2026-12-01T00:00:00Z"))))
        given(calendarService.findEvents(1L, yearAgo, yearLater)).willReturn(emptyList())

        assertNull(service.build(1L, null).lookup)
        assertNull(service.build(1L, null, "흰옷에 묻은 김치 국물은 어떻게 빼요?").lookup)
        verify(calendarService, never()).findEvents(1L, yearAgo, yearLater)
        verify(shoppingService, never()).findPurchases(1L)
        verify(familyRecipeService, never()).findForAi(1L, emptyList())

        assertEquals(LifeLookup(events = emptyList()), service.build(1L, null, "치과 예약 언제야?").lookup)
        assertNull(service.build(1L, null, "이불은 언제 빨아야 해?").lookup)
        assertEquals(LifeLookup(purchases = emptyList()), service.build(1L, null, "휴지 언제 샀지?").lookup)
        val done = service.build(1L, null, "욕실 청소 마지막으로 언제 했지?")
        assertEquals(LifeLookup(completions = listOf(LifeCompletion("욕실 청소", LocalDate.of(2026, 12, 1)))), done.lookup)
        assertTrue(LifeContext(lookup = LifeLookup(events = emptyList())).isPersonal())
    }

    @Test
    fun `완료한 일정은 지난 기록을 물을 때만 찾고 오늘부터의 일정에는 넣지 않는다`() {
        fun done(
            id: Long,
            startAt: String,
        ) = Instant.parse(startAt).let { CalendarEventResDto(id, "치과", it, it, completedAt = now) }
        given(calendarService.findEvents(1L, yearAgo, yearLater))
            .willReturn(listOf(done(1L, "2026-12-01T05:00:00Z"), done(2L, "2026-12-23T05:00:00Z"), done(3L, "2027-01-15T05:00:00Z")))

        val events = service.build(1L, null, "치과 언제 갔지?").lookup?.events

        assertEquals(listOf("2026-12-01T14:00+09:00"), events?.map { it.start.toString() })
    }

    @Test
    fun `먼 일정과 구매일과 레시피 본문을 요청한 회원의 것만 찾는다`() {
        val start = Instant.parse("2027-01-15T05:00:00Z")
        given(calendarService.findEvents(1L, yearAgo, yearLater)).willReturn(listOf(CalendarEventResDto(1L, "치과", start, start)))
        given(shoppingService.findPurchases(1L)).willReturn(listOf(PurchaseResDto("휴지", Instant.parse("2026-12-02T16:00:00Z"))))
        given(familyRecipeService.findTitlesForAi(1L)).willReturn(listOf("할머니 김치찌개"))
        given(familyRecipeService.findForAi(1L, listOf("할머니 김치찌개"))).willReturn(listOf(recipe("할머니 김치찌개")))

        assertEquals(
            listOf("치과"),
            service
                .build(1L, null, "다음 달 치과 언제야?")
                .lookup
                ?.events
                ?.map { it.title },
        )
        // UTC로는 2일이지만 한국은 3일이다.
        val bought = service.build(1L, null, "그거 언제 샀지?", "휴지 얼마나 남았지?").lookup
        assertEquals(listOf(LifePurchase("휴지", LocalDate.of(2026, 12, 3))), bought?.purchases)
        assertEquals(
            listOf("끓인다"),
            service
                .build(1L, null, "엄마 김치찌개 어떻게 끓였지?")
                .lookup
                ?.recipes
                ?.single()
                ?.steps,
        )

        // 본문을 넣은 레시피만 근거로 알린다. 늘 넣는 제목은 근거가 아니다.
        val familyItemIds = mutableSetOf<Long>()
        service.build(1L, null, "휴지 언제 샀지?", familyItemIds = familyItemIds)
        assertEquals(emptySet(), familyItemIds)
        service.build(1L, null, "엄마 김치찌개 어떻게 끓였지?", familyItemIds = familyItemIds)
        assertEquals(setOf(recipe("할머니 김치찌개").id), familyItemIds)

        listOf("다음 달 치과 언제야?", "휴지 언제 샀지?", "엄마 김치찌개 어떻게 끓였지?").forEach {
            val other = service.build(2L, null, it).lookup
            assertTrue(other?.events.isNullOrEmpty() && other?.purchases.isNullOrEmpty() && other?.recipes.isNullOrEmpty(), it)
        }
    }

    @Test
    fun `기록 묻기를 켰을 때만 찾고 꺼져 있으면 전과 같다`() {
        val question = "이번 달 고정 지출 얼마야?"
        val bills = LifeRecords("고정 지출", listOf("월세"))
        givenRecords(1L, question, BILL, bills)

        assertNull(service.build(1L, null, question).lookup?.records)
        verifyNoInteractions(lifeRecordService)

        val on = service(recordsEnabled = true)
        assertEquals(LifeLookup(records = listOf(bills)), on.build(1L, null, question).lookup)
        // 기록을 물었으면 기간이 있어도 묻지 않은 일정은 찾지 않는다. 한 번은 꺼져 있을 때 찾은 것이다.
        verify(calendarService, times(1)).findEvents(1L, yearAgo, yearLater)
        assertNull(on.build(1L, null, "안녕").lookup)
        assertNull(on.build(1L, null).lookup)
        // 통화도 같은 것을 찾는다.
        assertEquals(LifeLookup(records = listOf(bills)), on.lookUp(1L, question, null))
        // 찾기가 실패하면 없다고 하지 않는다.
        given(lifeRecordService.find(2L, RecordAsk(BILL), LifeQuestion(question, null, today))).willThrow(IllegalStateException("down"))
        assertNull(on.lookUp(2L, question, null))
    }

    @Test
    fun `다른 사람의 글을 넣은 답변은 다시 쓰지 못하게 없는 근거를 남긴다`() {
        val on = service(recordsEnabled = true)
        val received = "엄마가 올린 소식 있어?"
        givenRecords(1L, received, RECEIVED_POST, LifeRecords("받은 소식", listOf("김장했다"), byOthers = true))
        givenRecords(1L, "공과금 언제 내야 해?", BILL, LifeRecords("고정 지출", listOf("월세")))

        val mine = mutableSetOf<Long>()
        on.build(1L, null, "공과금 언제 내야 해?", familyItemIds = mine)
        assertEquals(emptySet(), mine)

        val others = mutableSetOf<Long>()
        on.build(1L, null, received, familyItemIds = others)
        assertEquals(setOf(0L), others)
    }

    private fun givenRecords(
        memberId: Long,
        question: String,
        topic: RecordTopic,
        records: LifeRecords,
    ) = given(lifeRecordService.find(memberId, RecordAsk(topic), LifeQuestion(question, null, today))).willReturn(records)

    @Test
    fun `캘린더 동의가 없거나 조회가 실패하면 없다고 하지 않고 비워 둔다`() {
        given(calendarService.findEvents(1L, yearAgo, yearLater)).willReturn(null)
        given(shoppingService.findPurchases(1L)).willThrow(IllegalStateException("down"))

        assertNull(service.build(1L, null, "다음 달 치과 언제야?").lookup)
        assertNull(service.build(1L, null, "휴지 언제 샀지?").lookup)
    }

    @Test
    fun `목록과 글자 수에 상한이 있고 이모지를 반으로 자르지 않는다`() {
        assertEquals(30, toShoppingNames(List(100) { item("물건$it", null) }).size)
        assertEquals("🍲".repeat(60), toLifeText("🍲".repeat(100)))
        assertNull(toLifeText(" \n "))
    }

    private fun callMemo(vararg familyItemIds: Long) =
        AiCallMemo(
            callId = 5L,
            memberId = 1L,
            summary = "저녁을 정했다.",
            decisions = listOf("장보기"),
            familyItemIds = familyItemIds.toList(),
            createdAt = now,
        )

    private fun routine(
        name: String,
        nextDueAt: Instant?,
        lastCompletedAt: Instant? = null,
    ) = RoutineResDto(
        id = 1L,
        name = name,
        category = RoutineCategory.entries.first(),
        cycleDays = 7,
        source = CycleSource.entries.first(),
        lastCompletedAt = lastCompletedAt,
        nextDueAt = nextDueAt,
        createdAt = now,
    )

    private val today = LocalDate.of(2026, 12, 23)

    // 한국 날짜 12월 23일의 1년 전 0시와, 1년 뒤 날의 다음 날 0시
    private val yearAgo = Instant.parse("2025-12-22T15:00:00Z")
    private val yearLater = Instant.parse("2027-12-23T15:00:00Z")

    private fun recipe(title: String) =
        FamilyRecipeResDto(
            id = 1L,
            authorMemberId = 2L,
            kind = FamilyRecipeKind.RECIPE,
            title = title,
            body = "",
            ingredients = emptyList(),
            steps = listOf("끓인다"),
            status = ApprovalStatus.APPROVED,
            reviewedByMemberId = 1L,
            createdAt = now,
        )

    private fun item(
        name: String,
        quantity: String?,
        checked: Boolean = false,
    ) = ShoppingItem(memberId = 1L, name = name, quantity = quantity, checked = checked, id = 1L).toResDto()
}
