package com.cklob.momishere.domain.calendar

import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.domain.pattern.CycleSource
import com.cklob.momishere.domain.routine.RoutineCategory
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.springframework.http.HttpStatus
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CalendarServiceImplTest {
    private val settingRepository = mock(CalendarSyncSettingRepository::class.java)
    private val eventRepository = mock(CalendarEventRepository::class.java)
    private val consentService = mock(ConsentService::class.java)
    private val weatherProvider = mock(WeatherProvider::class.java)
    private val routineService = mock(RoutineService::class.java)

    private val zone = ZoneId.of("Asia/Seoul")
    private val fixedClock =
        Clock.fixed(
            LocalDate
                .of(2026, 12, 18)
                .atTime(9, 0)
                .atZone(zone)
                .toInstant(),
            zone,
        )

    private val service =
        CalendarServiceImpl(
            calendarSyncSettingRepository = settingRepository,
            calendarEventRepository = eventRepository,
            consentService = consentService,
            weatherProvider = weatherProvider,
            routineService = routineService,
            clock = fixedClock,
        )

    @Test
    fun `연동이 켜져 있고 동의가 있으면 해당 월의 일정과 집안일을 함께 돌려준다`() {
        val memberId = 1L
        val monthStart = LocalDate.of(2026, 12, 1).atStartOfDay(zone).toInstant()
        val nextMonthStart = LocalDate.of(2027, 1, 1).atStartOfDay(zone).toInstant()
        val eventStart =
            LocalDate
                .of(2026, 12, 4)
                .atTime(14, 0)
                .atZone(zone)
                .toInstant()
        val eventEnd =
            LocalDate
                .of(2026, 12, 4)
                .atTime(15, 0)
                .atZone(zone)
                .toInstant()

        given(settingRepository.findByMemberId(memberId)).willReturn(CalendarSyncSetting(memberId = memberId, enabled = true))
        given(consentService.isAgreed(memberId, ConsentType.CALENDAR_INTEGRATION)).willReturn(true)
        given(
            eventRepository.findAllByMemberIdAndStartAtGreaterThanEqualAndStartAtLessThanOrderByStartAtAsc(
                memberId,
                monthStart,
                nextMonthStart,
            ),
        ).willReturn(
            listOf(
                CalendarEvent(id = 10L, memberId = memberId, title = "치과 예약", startAt = eventStart, endAt = eventEnd),
            ),
        )
        given(routineService.listRoutines(memberId)).willReturn(
            listOf(
                RoutineResDto(
                    id = 3L,
                    name = "빨래",
                    category = RoutineCategory.LAUNDRY,
                    cycleDays = 14,
                    source = CycleSource.OBSERVED,
                    lastCompletedAt =
                        LocalDate
                            .of(2026, 11, 20)
                            .atTime(10, 0)
                            .atZone(zone)
                            .toInstant(),
                    nextDueAt =
                        LocalDate
                            .of(2026, 12, 4)
                            .atTime(10, 0)
                            .atZone(zone)
                            .toInstant(),
                    createdAt = Instant.parse("2026-01-01T00:00:00Z"),
                ),
            ),
        )

        val res = service.getMonth(memberId, CalendarMonthReqDto(year = 2026, month = 12))

        assertEquals(2026, res.year)
        assertEquals(12, res.month)
        assertTrue(res.calendarIntegrated)
        assertEquals(listOf(LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 18)), res.days.map { it.date })
        assertEquals(listOf("치과 예약"), res.days[0].events.map { it.title })
        assertEquals(listOf("빨래"), res.days[0].chores.map { it.title })
        assertEquals(emptyList(), res.days[1].events)
        assertEquals(listOf("빨래"), res.days[1].chores.map { it.title })
    }

    @Test
    fun `캘린더 연동이 꺼져 있으면 일정은 조회하지 않고 집안일만 돌려준다`() {
        val memberId = 1L
        val monthStart = LocalDate.of(2026, 12, 1).atStartOfDay(zone).toInstant()
        val nextMonthStart = LocalDate.of(2027, 1, 1).atStartOfDay(zone).toInstant()

        given(settingRepository.findByMemberId(memberId)).willReturn(CalendarSyncSetting(memberId = memberId, enabled = false))
        given(consentService.isAgreed(memberId, ConsentType.CALENDAR_INTEGRATION)).willReturn(true)
        given(routineService.listRoutines(memberId)).willReturn(
            listOf(
                RoutineResDto(
                    id = 3L,
                    name = "분리수거",
                    category = RoutineCategory.RECYCLING,
                    cycleDays = 30,
                    source = CycleSource.OBSERVED,
                    lastCompletedAt =
                        LocalDate
                            .of(2026, 11, 10)
                            .atTime(10, 0)
                            .atZone(zone)
                            .toInstant(),
                    nextDueAt =
                        LocalDate
                            .of(2026, 12, 10)
                            .atTime(10, 0)
                            .atZone(zone)
                            .toInstant(),
                    createdAt = Instant.parse("2026-01-01T00:00:00Z"),
                ),
            ),
        )

        val res = service.getMonth(memberId, CalendarMonthReqDto(year = 2026, month = 12))

        assertFalse(res.calendarIntegrated)
        assertEquals(1, res.days.size)
        assertEquals(emptyList(), res.days[0].events)
        assertEquals(listOf("분리수거"), res.days[0].chores.map { it.title })
        verify(eventRepository, never())
            .findAllByMemberIdAndStartAtGreaterThanEqualAndStartAtLessThanOrderByStartAtAsc(
                memberId,
                monthStart,
                nextMonthStart,
            )
    }

    @Test
    fun `현재 월 기준 전후 12개월을 벗어나면 400 예외를 던진다`() {
        val pastEx =
            assertFailsWith<ExpectedException> {
                service.getMonth(1L, CalendarMonthReqDto(year = 2025, month = 11))
            }
        assertEquals(HttpStatus.BAD_REQUEST, pastEx.status)

        val futureEx =
            assertFailsWith<ExpectedException> {
                service.getMonth(1L, CalendarMonthReqDto(year = 2028, month = 1))
            }
        assertEquals(HttpStatus.BAD_REQUEST, futureEx.status)
    }

    @Test
    fun `year나 month가 비어 있으면 400 예외를 던진다`() {
        val missingYear =
            assertFailsWith<ExpectedException> {
                service.getMonth(1L, CalendarMonthReqDto(year = null, month = 12))
            }
        assertEquals(HttpStatus.BAD_REQUEST, missingYear.status)

        val missingMonth =
            assertFailsWith<ExpectedException> {
                service.getMonth(1L, CalendarMonthReqDto(year = 2026, month = null))
            }
        assertEquals(HttpStatus.BAD_REQUEST, missingMonth.status)
    }
}
