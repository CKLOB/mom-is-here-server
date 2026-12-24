package com.cklob.momishere.domain.schedule

import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.calendar.CalendarEventSource
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.calendar.CreateCalendarEventReqDto
import com.cklob.momishere.domain.calendar.UpdateCalendarEventReqDto
import com.cklob.momishere.domain.pattern.CycleSource
import com.cklob.momishere.domain.routine.CreateRoutineReqDto
import com.cklob.momishere.domain.routine.RepeatDetail
import com.cklob.momishere.domain.routine.RoutineCategory
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.domain.routine.UpdateRoutineReqDto
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.springframework.http.HttpStatus
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** 지금은 2026-12-24(목) 10:00이다. */
class ScheduleServiceImplTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val calendarService = mock(CalendarService::class.java)
    private val routineService = mock(RoutineService::class.java)
    private val service = ScheduleServiceImpl(calendarService, routineService, Clock.fixed(at("2026-12-24T10:00"), zone))

    @Test
    fun `일정과 반복을 날짜순 한 목록으로 주고 같은 id는 kind로 구분한다`() {
        givenEvents("2026-12-24", "2026-12-31", event(3L, "치과", "2026-12-24T14:00", "2026-12-24T15:00", location = "강남역"))
        givenRoutines(routine(3L, "빨래", cycleDays = 3, due = "2026-12-24T18:00"))

        val res = list("2026-12-24", "2026-12-31")

        assertFalse(res.calendarIntegrated)
        assertEquals(
            listOf(
                "2026-12-24 REPEAT 3",
                "2026-12-24 EVENT 3",
                "2026-12-27 REPEAT 3",
                "2026-12-30 REPEAT 3",
            ),
            res.schedules.map { "${it.date} ${it.kind} ${it.id}" },
        )
        assertEquals(
            ScheduleResDto(
                id = 3L,
                kind = ScheduleKind.EVENT,
                title = "치과",
                date = LocalDate.parse("2026-12-24"),
                startAt = at("2026-12-24T14:00"),
                endAt = at("2026-12-24T15:00"),
                allDay = false,
                location = "강남역",
                repeat = ScheduleRepeat.NONE,
            ),
            res.schedules[1],
        )
        assertEquals(
            ScheduleResDto(
                id = 3L,
                kind = ScheduleKind.REPEAT,
                title = "빨래",
                date = LocalDate.parse("2026-12-24"),
                allDay = true,
                repeat = ScheduleRepeat.CYCLE,
                cycleDays = 3,
                category = RoutineCategory.LAUNDRY,
                completedToday = false,
            ),
            res.schedules[0],
        )
    }

    @Test
    fun `여러 날 일정은 한 번만 주고 먼저 시작했으면 기간의 첫날에 놓는다`() {
        givenEvents(
            "2026-12-26",
            "2026-12-26",
            event(1L, "제주 여행", "2026-12-25T00:00", "2026-12-28T00:00", allDay = true),
            event(2L, "아침 회의", "2026-12-26T00:00", "2026-12-26T01:00"),
        )
        givenRoutines()

        val res = list("2026-12-26", "2026-12-26").schedules

        assertEquals(listOf("제주 여행", "아침 회의"), res.map { it.title })
        assertEquals(List(2) { LocalDate.parse("2026-12-26") }, res.map { it.date })
        assertEquals(at("2026-12-25T00:00") to at("2026-12-28T00:00"), res[0].startAt to res[0].endAt)
    }

    @Test
    fun `한국 시간 자정으로 날짜를 나눈다`() {
        givenEvents("2026-12-24", "2026-12-25", event(1L, "성탄 미사", "2026-12-25T00:00", "2026-12-25T01:00"))
        // 23시 59분과 0시는 UTC로 같은 날이다.
        givenRoutines(
            routine(1L, "문단속", cycleDays = 30, due = "2026-12-24T23:59"),
            routine(2L, "환기", cycleDays = 30, due = "2026-12-25T00:00"),
        )

        assertEquals(
            listOf("2026-12-24 문단속", "2026-12-25 환기", "2026-12-25 성탄 미사"),
            list("2026-12-24", "2026-12-25").schedules.map { "${it.date} ${it.title}" },
        )
    }

    @Test
    fun `밀린 반복은 오늘에 놓고 그 뒤 날짜는 오늘부터 센다`() {
        givenEvents("2026-12-20", "2027-01-02")
        givenRoutines(
            routine(1L, "빨래", cycleDays = 7, due = "2026-12-20T09:00"),
            routine(2L, "분리수거", weekdays = listOf(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY), due = "2026-12-22T18:00"),
        )

        val res = list("2026-12-20", "2027-01-02").schedules

        assertEquals(listOf("2026-12-24 true", "2026-12-31 false"), res.filter { it.id == 1L }.map { "${it.date} ${it.overdue}" })
        assertEquals(
            listOf("2026-12-24 true", "2026-12-25 false", "2026-12-29 false", "2027-01-01 false"),
            res.filter { it.id == 2L }.map { "${it.date} ${it.overdue}" },
        )
        assertEquals(listOf(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY), res.first { it.id == 2L }.weekdays)
        assertEquals(ScheduleRepeat.WEEKDAYS, res.first { it.id == 2L }.repeat)
    }

    @Test
    fun `오늘 끝낸 반복은 오늘에 완료로 남고 다음 날짜는 완료가 아니다`() {
        givenEvents("2026-12-24", "2026-12-31")
        givenRoutines(routine(1L, "빨래", cycleDays = 7, due = "2026-12-31T09:00"))
        given(routineService.findCompletedRoutineIds(1L, at("2026-12-24T00:00"), at("2026-12-25T00:00"))).willReturn(setOf(1L))

        assertEquals(
            listOf("2026-12-24 true", "2026-12-31 false"),
            list("2026-12-24", "2026-12-31").schedules.map { "${it.date} ${it.completedToday}" },
        )
        givenEvents("2026-12-25", "2026-12-31")
        assertEquals(listOf("2026-12-31"), list("2026-12-25", "2026-12-31").schedules.map { "${it.date}" })
    }

    @Test
    fun `예전에 만든 한 번만 할 일은 반복 없는 REPEAT로 하루만 나오고 밀렸으면 오늘 나온다`() {
        givenEvents("2026-12-24", "2027-01-24")
        givenRoutines(once(1L, "세탁소 들르기", "2026-12-20T18:00"), once(2L, "서류 떼기", "2027-01-05T18:00"))

        val res = list("2026-12-24", "2027-01-24").schedules

        assertEquals(listOf("2026-12-24 1 true", "2027-01-05 2 false"), res.map { "${it.date} ${it.id} ${it.overdue}" })
        assertEquals(setOf(ScheduleKind.REPEAT to ScheduleRepeat.NONE), res.map { it.kind to it.repeat }.toSet())
        assertEquals(listOf<Boolean?>(false, false), res.map { it.completedToday })
    }

    @Test
    fun `기간은 62일까지고 이번 달 앞뒤 12개월 안이어야 한다`() {
        givenEvents("2026-12-01", "2027-01-31")
        givenEvents("2027-12-01", "2027-12-31")
        givenRoutines()

        assertEquals(emptyList(), list("2026-12-01", "2027-01-31").schedules)
        assertEquals(emptyList(), list("2027-12-01", "2027-12-31").schedules)
        listOf(
            "2026-12-01" to "2027-02-01",
            "2026-12-25" to "2026-12-24",
            "2025-11-30" to "2025-12-01",
            "2027-12-31" to "2028-01-01",
        ).forEach { (from, to) -> assertStatus(HttpStatus.BAD_REQUEST) { list(from, to) } }
    }

    @Test
    fun `반복이 없으면 일정으로 저장하고 종일과 휴대폰 식별자를 그대로 넘긴다`() {
        val start = at("2026-12-25T00:00")
        val end = at("2026-12-28T00:00")
        given(calendarService.addEvent(1L, CreateCalendarEventReqDto("제주 여행", start, end, allDay = true, location = "제주 공항")))
            .willReturn(event(10L, "제주 여행", "2026-12-25T00:00", "2026-12-28T00:00", allDay = true, location = "제주 공항"))
        given(calendarService.addEvent(1L, CreateCalendarEventReqDto("회의", start, end, externalId = "ios-1")))
            .willReturn(event(11L, "회의", "2026-12-25T00:00", "2026-12-28T00:00").copy(externalId = "ios-1"))

        val trip =
            service.createSchedule(
                1L,
                req("제주 여행", ScheduleRepeat.NONE, startAt = start, endAt = end).copy(allDay = true, location = "제주 공항"),
            )
        val phone = service.createSchedule(1L, req("회의", ScheduleRepeat.NONE, startAt = start, endAt = end).copy(externalId = "ios-1"))

        assertEquals(ScheduleKind.EVENT to 10L, trip.kind to trip.id)
        assertEquals(LocalDate.parse("2026-12-25"), trip.date)
        assertNull(trip.completedToday)
        assertEquals("ios-1", phone.externalId)
        verifyNoInteractions(routineService)
    }

    @Test
    fun `며칠마다나 요일이면 루틴으로 저장하고 첫 예정일을 준다`() {
        val weekdays = setOf(DayOfWeek.FRIDAY)
        given(
            routineService.createRoutine(
                1L,
                CreateRoutineReqDto("빨래", RoutineCategory.LAUNDRY, initialCycleDays = 3),
                RepeatDetail(null, null),
            ),
        ).willReturn(routine(5L, "빨래", cycleDays = 3, due = "2026-12-27T10:00"))
        given(
            routineService.createRoutine(
                1L,
                CreateRoutineReqDto("분리수거", RoutineCategory.OTHER, weekdays = weekdays),
                RepeatDetail(null, null),
            ),
        ).willReturn(routine(6L, "분리수거", weekdays = weekdays.toList(), due = "2026-12-25T18:00"))

        val cycle =
            service.createSchedule(1L, req("빨래", ScheduleRepeat.CYCLE, cycleDays = 3).copy(category = RoutineCategory.LAUNDRY))
        val weekly = service.createSchedule(1L, req("분리수거", ScheduleRepeat.WEEKDAYS, weekdays = weekdays))

        assertEquals("2026-12-27 REPEAT 5 3", "${cycle.date} ${cycle.kind} ${cycle.id} ${cycle.cycleDays}")
        assertEquals("2026-12-25 REPEAT 6 [FRIDAY]", "${weekly.date} ${weekly.kind} ${weekly.id} ${weekly.weekdays}")
        verifyNoInteractions(calendarService)
    }

    @Test
    fun `반복의 시각과 장소를 저장하고 startAt과 endAt은 비운 채 새 필드로 준다`() {
        val saved = routine(5L, "분리수거", cycleDays = 3, due = "2026-12-27T20:00").copy(repeatTime = EVENING, location = "1층 수거장")
        val detail = RepeatDetail(EVENING, "1층 수거장")
        given(routineService.createRoutine(1L, CreateRoutineReqDto("분리수거", RoutineCategory.OTHER, initialCycleDays = 3), detail))
            .willReturn(saved)
        given(routineService.findRoutine(1L, 5L)).willReturn(saved)
        given(routineService.updateRoutine(1L, 5L, UpdateRoutineReqDto(name = "분리수거", cycleDays = 3), detail)).willReturn(saved)
        given(routineService.updateRoutine(1L, 5L, UpdateRoutineReqDto(name = "분리수거", cycleDays = 3), RepeatDetail(null, null)))
            .willReturn(saved.copy(repeatTime = null, location = null))
        val req = req("분리수거", ScheduleRepeat.CYCLE, cycleDays = 3)
        val timed = req.copy(repeatTime = EVENING, location = " 1층 수거장 ")

        val created = service.createSchedule(1L, timed)

        assertEquals(EVENING to "1층 수거장", created.repeatTime to created.location)
        assertEquals(listOf<Any?>(null, null, true), listOf(created.startAt, created.endAt, created.allDay))
        assertEquals(created, service.updateSchedule(1L, ScheduleKind.REPEAT, 5L, timed))
        val cleared = service.updateSchedule(1L, ScheduleKind.REPEAT, 5L, req.copy(location = " "))
        assertEquals(null to null, cleared.repeatTime to cleared.location)
    }

    @Test
    fun `같은 날이면 시각이 없는 것부터 반복과 일정을 시각순으로 섞는다`() {
        givenEvents(
            "2026-12-24",
            "2026-12-25",
            event(1L, "치과", "2026-12-24T14:00", "2026-12-24T15:00"),
            event(2L, "저녁 약속", "2026-12-24T20:30", "2026-12-24T22:00"),
            event(3L, "연말 휴가", "2026-12-24T00:00", "2026-12-25T00:00", allDay = true),
        )
        givenRoutines(
            routine(4L, "분리수거", cycleDays = 1, due = "2026-12-22T20:00").copy(repeatTime = EVENING),
            routine(5L, "환기", cycleDays = 7, due = "2026-12-24T09:00").copy(repeatTime = LocalTime.of(9, 0)),
            routine(6L, "빨래", cycleDays = 7, due = "2026-12-24T18:00"),
        )

        val schedules = list("2026-12-24", "2026-12-25").schedules

        assertEquals(
            listOf("연말 휴가", "빨래", "환기", "치과", "분리수거", "저녁 약속", "분리수거"),
            schedules.map { it.title },
        )
        assertEquals(listOf(true, false), schedules.filter { it.id == 4L }.map { it.overdue })
    }

    @Test
    fun `반복 방식과 맞지 않는 값은 버리지 않고 400으로 거절한다`() {
        val now = at("2026-12-24T10:00")
        val friday = setOf(DayOfWeek.FRIDAY)
        listOf(
            req("빨래", ScheduleRepeat.NONE),
            req("빨래", ScheduleRepeat.NONE, startAt = now),
            req("빨래", ScheduleRepeat.NONE, startAt = now, endAt = now, cycleDays = 3),
            req("빨래", ScheduleRepeat.NONE, startAt = now, endAt = now, weekdays = friday),
            req("빨래", ScheduleRepeat.CYCLE),
            req("빨래", ScheduleRepeat.CYCLE, weekdays = friday),
            req("빨래", ScheduleRepeat.CYCLE, cycleDays = 3, weekdays = friday),
            req("빨래", ScheduleRepeat.CYCLE, cycleDays = 3, startAt = now, endAt = now),
            req("빨래", ScheduleRepeat.CYCLE, cycleDays = 3, startAt = now).copy(repeatTime = EVENING),
            req("빨래", ScheduleRepeat.NONE, startAt = now, endAt = now).copy(repeatTime = EVENING),
            req("빨래", ScheduleRepeat.CYCLE, cycleDays = 3).copy(externalId = "ios-1"),
            req("가".repeat(51), ScheduleRepeat.CYCLE, cycleDays = 3),
            req("빨래", ScheduleRepeat.WEEKDAYS),
            req("빨래", ScheduleRepeat.WEEKDAYS, cycleDays = 3),
        ).forEach { req -> assertStatus(HttpStatus.BAD_REQUEST) { service.createSchedule(1L, req) } }
        verifyNoInteractions(calendarService, routineService)
    }

    @Test
    fun `일정과 반복을 kind에 맞는 서비스로 고친다`() {
        val start = at("2026-12-25T14:00")
        val end = at("2026-12-25T15:00")
        given(calendarService.updateEvent(1L, 3L, UpdateCalendarEventReqDto("치과 검진", start, end, location = "강남역")))
            .willReturn(event(3L, "치과 검진", "2026-12-25T14:00", "2026-12-25T15:00", location = "강남역"))
        given(routineService.findRoutine(1L, 3L)).willReturn(routine(3L, "빨래", cycleDays = 3, due = "2026-12-20T10:00"))
        given(
            routineService.updateRoutine(
                1L,
                3L,
                UpdateRoutineReqDto(name = "이불 빨래", weekdays = setOf(DayOfWeek.FRIDAY)),
                RepeatDetail(null, null),
            ),
        ).willReturn(routine(3L, "이불 빨래", weekdays = listOf(DayOfWeek.FRIDAY), due = "2026-12-25T18:00"))

        val event =
            service.updateSchedule(
                1L,
                ScheduleKind.EVENT,
                3L,
                req("치과 검진", ScheduleRepeat.NONE, startAt = start, endAt = end).copy(location = "강남역"),
            )
        val repeat =
            service.updateSchedule(
                1L,
                ScheduleKind.REPEAT,
                3L,
                req("이불 빨래", ScheduleRepeat.WEEKDAYS, weekdays = setOf(DayOfWeek.FRIDAY)),
            )

        assertEquals("치과 검진" to "강남역", event.title to event.location)
        assertEquals("이불 빨래" to LocalDate.parse("2026-12-25"), repeat.title to repeat.date)
    }

    @Test
    fun `반복 여부는 바꿀 수 없고 한 번만 할 일은 이름만 고친다`() {
        val now = at("2026-12-24T10:00")
        given(routineService.findRoutine(1L, 1L)).willReturn(routine(1L, "빨래", cycleDays = 3, due = "2026-12-25T10:00"))
        given(routineService.findRoutine(1L, 2L)).willReturn(once(2L, "세탁소", "2026-12-25T18:00"))
        given(routineService.updateRoutine(1L, 2L, UpdateRoutineReqDto(name = "세탁소 들르기")))
            .willReturn(once(2L, "세탁소 들르기", "2026-12-25T18:00"))

        fun update(
            kind: ScheduleKind,
            id: Long,
            req: SaveScheduleReqDto,
        ) = service.updateSchedule(1L, kind, id, req)

        val none = req("세탁소 들르기", ScheduleRepeat.NONE)
        assertStatus(HttpStatus.BAD_REQUEST) { update(ScheduleKind.EVENT, 1L, req("빨래", ScheduleRepeat.CYCLE, cycleDays = 3)) }
        assertStatus(HttpStatus.BAD_REQUEST) { update(ScheduleKind.REPEAT, 1L, none.copy(startAt = now, endAt = now)) }
        assertStatus(HttpStatus.BAD_REQUEST) { update(ScheduleKind.REPEAT, 2L, req("빨래", ScheduleRepeat.CYCLE, cycleDays = 3)) }
        assertStatus(HttpStatus.BAD_REQUEST) { update(ScheduleKind.REPEAT, 2L, none.copy(startAt = now, endAt = now)) }
        assertStatus(HttpStatus.BAD_REQUEST) { update(ScheduleKind.REPEAT, 2L, none.copy(repeatTime = EVENING)) }
        assertStatus(HttpStatus.BAD_REQUEST) { update(ScheduleKind.REPEAT, 2L, none.copy(location = "세탁소")) }
        verifyNoInteractions(calendarService)

        val renamed = update(ScheduleKind.REPEAT, 2L, none)
        assertEquals("세탁소 들르기" to ScheduleRepeat.NONE, renamed.title to renamed.repeat)
    }

    @Test
    fun `없거나 다른 회원의 것이거나 이미 끝낸 반복은 404로 거절하고 건드리지 않는다`() {
        given(routineService.findRoutine(1L, 2L)).willReturn(once(2L, "세탁소", null))
        val req = req("빨래", ScheduleRepeat.CYCLE, cycleDays = 3)

        assertStatus(HttpStatus.NOT_FOUND) { service.updateSchedule(2L, ScheduleKind.REPEAT, 1L, req) }
        assertStatus(HttpStatus.NOT_FOUND) { service.deleteSchedule(2L, ScheduleKind.REPEAT, 1L) }
        assertStatus(HttpStatus.NOT_FOUND) { service.updateSchedule(1L, ScheduleKind.REPEAT, 2L, req) }
        verify(routineService, times(2)).findRoutine(2L, 1L)
        verify(routineService).findRoutine(1L, 2L)
        verifyNoMoreInteractions(routineService)
    }

    @Test
    fun `kind에 맞는 것만 지운다`() {
        given(routineService.findRoutine(1L, 3L)).willReturn(routine(3L, "빨래", cycleDays = 3, due = "2026-12-25T10:00"))

        service.deleteSchedule(1L, ScheduleKind.EVENT, 3L)
        verify(calendarService).deleteEvent(1L, 3L)
        verifyNoInteractions(routineService)

        service.deleteSchedule(1L, ScheduleKind.REPEAT, 3L)
        verify(routineService).deleteRoutine(1L, 3L)
        verifyNoMoreInteractions(calendarService)
    }

    @Test
    fun `완료한 일정은 완료한 시각을 알리고 completedToday는 전처럼 비워 둔다`() {
        val done = event(3L, "치과", "2026-12-24T09:00", "2026-12-24T09:30").copy(completedAt = at("2026-12-24T09:40"))
        givenEvents("2026-12-24", "2026-12-24", done, event(4L, "은행", "2026-12-24T14:00", "2026-12-24T15:00"))
        givenRoutines(routine(5L, "빨래", cycleDays = 3, due = "2026-12-24T18:00"))

        val schedules = list("2026-12-24", "2026-12-24").schedules

        assertEquals(mapOf(5L to null, 3L to at("2026-12-24T09:40"), 4L to null), schedules.associate { it.id to it.completedAt })
        assertEquals(mapOf(5L to false, 3L to null, 4L to null), schedules.associate { it.id to it.completedToday })
    }

    @Test
    fun `일정은 지금 완료하고 취소하며 반복은 루틴 API로만 한다`() {
        val now = at("2026-12-24T10:00")
        val event = event(3L, "치과", "2026-12-20T14:00", "2026-12-20T15:00")
        given(calendarService.changeCompletion(1L, 3L, now)).willReturn(event.copy(completedAt = now))
        given(calendarService.changeCompletion(1L, 3L, null)).willReturn(event)

        assertEquals(now, service.completeSchedule(1L, ScheduleKind.EVENT, 3L).completedAt)
        assertNull(service.cancelCompletion(1L, ScheduleKind.EVENT, 3L).completedAt)
        assertStatus(HttpStatus.BAD_REQUEST) { service.completeSchedule(1L, ScheduleKind.REPEAT, 3L) }
        assertStatus(HttpStatus.BAD_REQUEST) { service.cancelCompletion(1L, ScheduleKind.REPEAT, 3L) }
        verifyNoInteractions(routineService)
    }

    private fun list(
        from: String,
        to: String,
    ) = service.listSchedules(1L, ScheduleListReqDto(LocalDate.parse(from), LocalDate.parse(to)))

    private fun givenEvents(
        from: String,
        to: String,
        vararg events: CalendarEventResDto,
    ) {
        given(calendarService.findVisibleEvents(1L, LocalDate.parse(from), LocalDate.parse(to).plusDays(1))).willReturn(events.toList())
    }

    private fun givenRoutines(vararg routines: RoutineResDto) {
        given(routineService.listRoutines(1L)).willReturn(routines.toList())
    }

    private fun assertStatus(
        status: HttpStatus,
        block: () -> Unit,
    ) = assertEquals(status, assertFailsWith<ExpectedException> { block() }.status)

    private fun req(
        title: String,
        repeat: ScheduleRepeat,
        startAt: Instant? = null,
        endAt: Instant? = null,
        cycleDays: Int? = null,
        weekdays: Set<DayOfWeek>? = null,
    ) = SaveScheduleReqDto(title, repeat, startAt, endAt, cycleDays = cycleDays, weekdays = weekdays)

    private fun event(
        id: Long,
        title: String,
        startAt: String,
        endAt: String,
        allDay: Boolean = false,
        location: String? = null,
    ) = CalendarEventResDto(id, title, at(startAt), at(endAt), null, allDay, location, CalendarEventSource.MANUAL)

    private fun routine(
        id: Long,
        name: String,
        cycleDays: Int? = null,
        weekdays: List<DayOfWeek> = emptyList(),
        due: String?,
    ) = RoutineResDto(
        id = id,
        name = name,
        category = RoutineCategory.LAUNDRY,
        cycleDays = cycleDays,
        source = CycleSource.OBSERVED,
        lastCompletedAt = null,
        nextDueAt = due?.let(::at),
        createdAt = at("2026-11-01T09:00"),
        weekdays = weekdays,
    )

    private fun once(
        id: Long,
        name: String,
        due: String?,
    ) = routine(id, name, due = due).copy(oneTime = true)

    private companion object {
        val EVENING: LocalTime = LocalTime.of(20, 0)
    }

    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(zone).toInstant()
}
