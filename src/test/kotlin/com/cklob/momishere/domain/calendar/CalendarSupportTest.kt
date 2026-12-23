package com.cklob.momishere.domain.calendar

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.pattern.CycleSource
import com.cklob.momishere.domain.routine.RoutineCategory
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CalendarSupportTest {
    private val zone = ZoneId.of("Asia/Seoul")

    @Test
    fun `연동을 켰고 동의도 있으면 연동된 상태다`() {
        assertTrue(isCalendarIntegrated(syncEnabled = true, consentAgreed = true))
    }

    @Test
    fun `연동을 껐으면 동의가 있어도 연동된 상태가 아니다`() {
        assertFalse(isCalendarIntegrated(syncEnabled = false, consentAgreed = true))
    }

    @Test
    fun `동의가 없으면 연동을 켰어도 연동된 상태가 아니다`() {
        assertFalse(isCalendarIntegrated(syncEnabled = true, consentAgreed = false))
    }

    @Test
    fun `연동을 끄고 동의도 없으면 당연히 연동된 상태가 아니다`() {
        assertFalse(isCalendarIntegrated(syncEnabled = false, consentAgreed = false))
    }

    @Test
    fun `조회 범위는 기준 월 전후 12개월까지 허용하고 13개월부터 거절한다`() {
        val reference = YearMonth.of(2026, 12)

        assertTrue(isWithinMonthRange(YearMonth.of(2025, 12), reference))
        assertTrue(isWithinMonthRange(YearMonth.of(2026, 12), reference))
        assertTrue(isWithinMonthRange(YearMonth.of(2027, 12), reference))

        assertFalse(isWithinMonthRange(YearMonth.of(2025, 11), reference))
        assertFalse(isWithinMonthRange(YearMonth.of(2028, 1), reference))
    }

    @Test
    fun `월이 1에서 12 범위를 벗어나면 400 예외를 던진다`() {
        val ex = assertFailsWith<ExpectedException> { resolveTargetYearMonth(2026, 13) }
        assertEquals(HttpStatus.BAD_REQUEST, ex.status)
    }

    @Test
    fun `기준 예정일이 해당 월 안에 있으면 주기만큼 반복해 월말까지 계산한다`() {
        val routine =
            routine(
                id = 1L,
                name = "빨래",
                cycleDays = 7,
                lastCompletedAt = atSeoul(2026, 11, 27),
                nextDueAt = atSeoul(2026, 12, 4),
            )

        val dueDates = calculateChoreDueDatesInMonth(routine, YearMonth.of(2026, 12), zone)

        assertEquals(
            listOf(
                LocalDate.of(2026, 12, 4),
                LocalDate.of(2026, 12, 11),
                LocalDate.of(2026, 12, 18),
                LocalDate.of(2026, 12, 25),
            ),
            dueDates,
        )
    }

    @Test
    fun `기준 예정일이 이전 달에 있으면 주기를 더해 해당 월의 예정일을 계산한다`() {
        val routine =
            routine(
                id = 1L,
                name = "분리수거",
                cycleDays = 7,
                lastCompletedAt = atSeoul(2026, 11, 1),
                nextDueAt = atSeoul(2026, 11, 8),
            )

        val dueDates = calculateChoreDueDatesInMonth(routine, YearMonth.of(2026, 12), zone)

        assertEquals(
            listOf(
                LocalDate.of(2026, 12, 6),
                LocalDate.of(2026, 12, 13),
                LocalDate.of(2026, 12, 20),
                LocalDate.of(2026, 12, 27),
            ),
            dueDates,
        )
    }

    @Test
    fun `기준 예정일이 조회 월 이후라면 과거로 역산하지 않는다`() {
        val routine =
            routine(
                id = 1L,
                name = "청소",
                cycleDays = 7,
                lastCompletedAt = atSeoul(2026, 12, 15),
                nextDueAt = atSeoul(2026, 12, 22),
            )

        val dueDates = calculateChoreDueDatesInMonth(routine, YearMonth.of(2026, 11), zone)

        assertEquals(emptyList(), dueDates)
    }

    @Test
    fun `미루기로 nextDueAt이 밀렸으면 변경된 nextDueAt을 기준으로 계산한다`() {
        val routine =
            routine(
                id = 1L,
                name = "빨래",
                cycleDays = 10,
                lastCompletedAt = atSeoul(2026, 12, 1),
                nextDueAt = atSeoul(2026, 12, 13),
            )

        val dueDates = calculateChoreDueDatesInMonth(routine, YearMonth.of(2026, 12), zone)

        assertEquals(
            listOf(
                LocalDate.of(2026, 12, 13),
                LocalDate.of(2026, 12, 23),
            ),
            dueDates,
        )
    }

    @Test
    fun `nextDueAt이 없고 lastCompletedAt과 cycleDays만 있으면 둘로 예정일을 계산한다`() {
        val routine =
            routine(
                id = 1L,
                name = "환기",
                cycleDays = 15,
                lastCompletedAt = atSeoul(2026, 12, 1),
                nextDueAt = null,
            )

        val dueDates = calculateChoreDueDatesInMonth(routine, YearMonth.of(2026, 12), zone)

        assertEquals(
            listOf(
                LocalDate.of(2026, 12, 16),
                LocalDate.of(2026, 12, 31),
            ),
            dueDates,
        )
    }

    @Test
    fun `주기와 예정일이 모두 없으면 빈 목록을 돌려준다`() {
        val routine =
            routine(
                id = 1L,
                name = "미확정 루틴",
                cycleDays = null,
                lastCompletedAt = atSeoul(2026, 12, 1),
                nextDueAt = null,
            )

        assertEquals(emptyList(), calculateChoreDueDatesInMonth(routine, YearMonth.of(2026, 12), zone))
    }

    @Test
    fun `주기가 길어 조회 월을 건너뛰면 빈 목록을 돌려준다`() {
        val routine =
            routine(
                id = 1L,
                name = "필터 교체",
                cycleDays = 60,
                lastCompletedAt = atSeoul(2026, 9, 3),
                nextDueAt = atSeoul(2026, 11, 2),
            )

        assertEquals(emptyList(), calculateChoreDueDatesInMonth(routine, YearMonth.of(2026, 12), zone))
    }

    @Test
    fun `요일 반복이면 기준 예정일 뒤로 그 요일마다 계산하고 미룬 예정일도 넣는다`() {
        val weekdays = listOf(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY)
        val postponed =
            routine(id = 1L, name = "분리수거", cycleDays = null, lastCompletedAt = null, nextDueAt = atSeoul(2026, 12, 16))
                .copy(weekdays = weekdays)

        assertEquals(
            listOf(16, 18, 22, 25, 29).map { LocalDate.of(2026, 12, it) },
            calculateChoreDueDatesInMonth(postponed, YearMonth.of(2026, 12), zone),
        )
        assertEquals(
            listOf(1, 5, 8, 12, 15, 19, 22, 26, 29).map { LocalDate.of(2027, 1, it) },
            calculateChoreDueDatesInMonth(postponed, YearMonth.of(2027, 1), zone),
        )
        assertEquals(emptyList(), calculateChoreDueDatesInMonth(postponed, YearMonth.of(2026, 11), zone))
    }

    @Test
    fun `일정과 집안일을 날짜별로 묶고 빈 날은 생략하며 날짜 오름차순으로 정렬한다`() {
        val event1 =
            CalendarEventResDto(
                id = 2L,
                title = "저녁 약속",
                startAt = atSeoul(2026, 12, 10, 19),
                endAt = atSeoul(2026, 12, 10, 21),
            )
        val event2 =
            CalendarEventResDto(
                id = 1L,
                title = "치과",
                startAt = atSeoul(2026, 12, 10, 10),
                endAt = atSeoul(2026, 12, 10, 11),
            )
        val routine =
            routine(
                id = 5L,
                name = "분리수거",
                cycleDays = 20,
                lastCompletedAt = atSeoul(2026, 11, 20),
                nextDueAt = atSeoul(2026, 12, 10),
            )

        val days = assembleCalendarDays(YearMonth.of(2026, 12), listOf(event1, event2), listOf(routine), zone)

        assertEquals(listOf(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 30)), days.map { it.date })
        assertEquals(listOf(1L, 2L), days[0].events.map { it.id })
        assertEquals(listOf(5L), days[0].chores.map { it.routineId })
        assertEquals(emptyList(), days[1].events)
        assertEquals(listOf(5L), days[1].chores.map { it.routineId })
    }

    @Test
    fun `지난달에 시작해 이번 달까지 이어지는 일정은 1일에 한 번만 넣는다`() {
        val trip = CalendarEventResDto(1L, "여행", atSeoul(2026, 11, 29, 19), atSeoul(2026, 12, 3, 12))

        val days = assembleCalendarDays(YearMonth.of(2026, 12), listOf(trip), emptyList(), zone)

        assertEquals(listOf(LocalDate.of(2026, 12, 1) to listOf(trip)), days.map { it.date to it.events })
    }

    @Test
    fun `일정 알림은 시작 시각과 날씨를 회원 언어로 말하고 날씨가 없으면 빼고 말한다`() {
        val start = atSeoul(2026, 12, 24, 14)
        val rain = WeatherForecast("11", "비", 4.5, precipitationProbability = 60)

        assertEquals("14:00에 '치과' 일정이 있어요.", eventReminderMessage("치과", start, null, zone, MemberLanguage.KO))
        assertEquals(
            "14:00에 '치과' 일정이 있어요.\n우리 동네 날씨: 비 4.5°C, 강수확률 60%",
            eventReminderMessage("치과", start, rain, zone, MemberLanguage.KO),
        )
        assertEquals(
            "Dentist starts at 14:00.\nWeather in your area: Rain 4.5°C",
            eventReminderMessage("Dentist", start, rain.copy(precipitationProbability = null), zone, MemberLanguage.EN),
        )
        assertEquals(
            "14:00に「歯医者」の予定があります。\nお住まいの地域の天気: 雨 4.5°C、降水確率60%",
            eventReminderMessage("歯医者", start, rain, zone, MemberLanguage.JA),
        )
    }

    private fun routine(
        id: Long,
        name: String,
        cycleDays: Int?,
        lastCompletedAt: Instant?,
        nextDueAt: Instant?,
    ) = RoutineResDto(
        id = id,
        name = name,
        category = RoutineCategory.LAUNDRY,
        cycleDays = cycleDays,
        source = CycleSource.OBSERVED,
        lastCompletedAt = lastCompletedAt,
        nextDueAt = nextDueAt,
        createdAt = atSeoul(2026, 1, 1),
    )

    private fun atSeoul(
        year: Int,
        month: Int,
        day: Int,
        hour: Int = 9,
    ): Instant =
        LocalDate
            .of(year, month, day)
            .atTime(hour, 0)
            .atZone(zone)
            .toInstant()
}
