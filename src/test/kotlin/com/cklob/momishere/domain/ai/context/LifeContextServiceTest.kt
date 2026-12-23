package com.cklob.momishere.domain.ai.context

import com.cklob.momishere.domain.ai.call.CallMemoResDto
import com.cklob.momishere.domain.ai.call.CallMemoService
import com.cklob.momishere.domain.ai.memory.MemoryService
import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.calendar.UpcomingEventsResDto
import com.cklob.momishere.domain.calendar.WeatherForecast
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.domain.pattern.CycleSource
import com.cklob.momishere.domain.routine.RoutineCategory
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.domain.shopping.OwnedItem
import com.cklob.momishere.domain.shopping.ShoppingItem
import com.cklob.momishere.domain.shopping.ShoppingService
import com.cklob.momishere.domain.shopping.toResDto
import com.cklob.momishere.global.ai.client.models.LifeContext
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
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
    private val service =
        LifeContextService(
            calendarService = calendarService,
            routineService = routineService,
            shoppingService = shoppingService,
            familyRecipeService = familyRecipeService,
            callMemoService = callMemoService,
            memoryService = memoryService,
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
        given(calendarService.getUpcomingEvents(1L, UPCOMING_DAYS)).willReturn(UpcomingEventsResDto(true, listOf(event)))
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
        given(callMemoService.findRecent(1L, 7L)).willReturn(listOf(CallMemoResDto(5L, now, "저녁을 정했다.", listOf("장보기"))))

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
    fun `목록과 글자 수에 상한이 있고 이모지를 반으로 자르지 않는다`() {
        assertEquals(30, toShoppingNames(List(100) { item("물건$it", null) }).size)
        assertEquals("🍲".repeat(60), toLifeText("🍲".repeat(100)))
        assertNull(toLifeText(" \n "))
    }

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

    private fun item(
        name: String,
        quantity: String?,
        checked: Boolean = false,
    ) = ShoppingItem(memberId = 1L, name = name, quantity = quantity, checked = checked, id = 1L).toResDto()
}
