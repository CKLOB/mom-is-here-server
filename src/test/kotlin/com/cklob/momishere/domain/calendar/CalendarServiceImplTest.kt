package com.cklob.momishere.domain.calendar

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.domain.pattern.CycleSource
import com.cklob.momishere.domain.routine.RoutineCategory
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.currentTxState
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.transactionalProxy
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyCollection
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.BDDMockito.given
import org.mockito.BDDMockito.willThrow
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CalendarServiceImplTest {
    private val settingRepository = mock(CalendarSyncSettingRepository::class.java)
    private val eventRepository = mock(CalendarEventRepository::class.java)
    private val consentService = mock(ConsentService::class.java)
    private val weatherProvider = mock(WeatherProvider::class.java)
    private val routineService = mock(RoutineService::class.java)
    private val memberService =
        mock(MemberService::class.java).apply {
            given(findLanguage(anyLong())).willReturn(MemberLanguage.KO)
        }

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

    private val service = service(manualEvents = false)

    private fun service(manualEvents: Boolean) =
        CalendarServiceImpl(
            calendarSyncSettingRepository = settingRepository,
            calendarEventRepository = eventRepository,
            consentService = consentService,
            weatherProvider = weatherProvider,
            routineService = routineService,
            memberService = memberService,
            manualEventsProperties = AiManualEventsProperties(manualEvents),
            clock = fixedClock,
        )

    /** AI가 쓰는 모든 조회에서 [memberId]에게 나온 일정의 ID. 조회할 수 없으면 null이다. */
    private fun idsForAi(
        service: CalendarService,
        memberId: Long = 1L,
    ): List<List<Long>?> {
        val from = LocalDate.of(2026, 12, 18).atStartOfDay(zone).toInstant()
        return listOf(
            service.getTodayEvents(memberId),
            service.findEvents(memberId, from, from.plusSeconds(86_400)),
            service.getUpcomingEvents(memberId, 7L).let { res -> res.events.takeIf { res.calendarIntegrated != false } },
        ).map { events -> events?.map { it.id } }
    }

    /** 회원 1의 오늘 일정: 7은 직접 적은 것, 8은 휴대폰에서 온 것, 9는 출처를 모르는 옛 일정이다. */
    private fun stubEventsOfAllSources() {
        val start = Instant.parse("2026-12-18T01:00:00Z")
        val events =
            listOf(
                manualEvent(7L, start),
                CalendarEvent(id = 8L, memberId = 1L, title = "회의", startAt = start, endAt = start, externalId = "ios-1"),
                CalendarEvent(id = 9L, memberId = 1L, title = "옛 일정", startAt = start, endAt = start),
            )

        fun find(
            memberId: Long,
            sources: Collection<CalendarEventSource>,
        ) = events.filter { it.memberId == memberId && it.source in sources }

        given(eventRepository.findOverlapping(anyLong(), anyInstant(), anyInstant(), anySources()))
            .willAnswer { find(it.getArgument(0), it.getArgument(3)) }
        given(
            eventRepository.findAllByMemberIdAndSourceInAndStartAtGreaterThanEqualAndStartAtLessThanOrderByStartAtAsc(
                anyLong(),
                anySources(),
                anyInstant(),
                anyInstant(),
            ),
        ).willAnswer { find(it.getArgument(0), it.getArgument(1)) }
        given(
            eventRepository.findTop50ByMemberIdAndSourceInAndEndAtAfterAndStartAtBeforeOrderByStartAtAsc(
                anyLong(),
                anySources(),
                anyInstant(),
                anyInstant(),
            ),
        ).willAnswer { find(it.getArgument(0), it.getArgument(1)) }
    }

    private fun anyInstant(): Instant = any(Instant::class.java) ?: Instant.EPOCH

    private fun anySources(): Collection<CalendarEventSource> = anyCollection()

    private fun stubIntegration(
        enabled: Boolean,
        agreed: Boolean,
    ) {
        given(settingRepository.findByMemberId(1L)).willReturn(CalendarSyncSetting(memberId = 1L, enabled = enabled))
        given(consentService.isAgreed(1L, ConsentType.CALENDAR_INTEGRATION)).willReturn(agreed)
    }

    @Test
    fun `직접 적은 일정을 AI에 써도 휴대폰 일정과 출처를 모르는 옛 일정은 연동과 동의가 모두 있어야 나온다`() {
        val service = service(manualEvents = true)
        stubEventsOfAllSources()

        listOf(false to false, false to true, true to false).forEach { (enabled, agreed) ->
            stubIntegration(enabled, agreed)
            assertEquals(List(3) { listOf(7L) }, idsForAi(service), "enabled=$enabled agreed=$agreed")
            assertFalse(service.canUseForAi(1L, CalendarEventSource.DEVICE))
            assertTrue(service.canUseForAi(1L, CalendarEventSource.MANUAL))
            assertEquals(List(3) { emptyList() }, idsForAi(service, memberId = 2L))
        }
        stubIntegration(enabled = true, agreed = true)
        assertEquals(List(3) { listOf(7L, 8L, 9L) }, idsForAi(service))
        assertTrue(CalendarEventSource.entries.all { service.canUseForAi(1L, it) })
    }

    @Test
    fun `설정이 꺼져 있으면 연동이나 동의가 없는 회원의 일정은 직접 적은 것도 AI가 보지 못한다`() {
        stubEventsOfAllSources()

        listOf(false to false, false to true, true to false).forEach { (enabled, agreed) ->
            stubIntegration(enabled, agreed)
            assertEquals(listOf(null, null, null), idsForAi(service), "enabled=$enabled agreed=$agreed")
            assertEquals(UpcomingEventsResDto(calendarIntegrated = false, events = emptyList()), service.getUpcomingEvents(1L, 7L))
            assertTrue(CalendarEventSource.entries.none { service.canUseForAi(1L, it) })
        }
        stubIntegration(enabled = true, agreed = true)
        assertEquals(List(3) { listOf(7L, 8L, 9L) }, idsForAi(service))
        assertEquals(true, service.getUpcomingEvents(1L, 7L).calendarIntegrated)
    }

    @Test
    fun `직접 적은 일정을 AI에 써도 앱에는 연동하지 않았다고 알리고 AI에는 연동 여부를 알리지 않는다`() {
        val service = service(manualEvents = true)
        stubEventsOfAllSources()
        stubIntegration(enabled = true, agreed = false)

        assertNull(service.getUpcomingEvents(1L, 7L).calendarIntegrated)
        assertFalse(service.isIntegrated(1L))
        assertFalse(service.getToday(1L).calendarIntegrated)
        assertNull(service.findEventStartTimes(1L, Instant.EPOCH, Instant.EPOCH))

        stubIntegration(enabled = true, agreed = true)
        assertEquals(true, service.getUpcomingEvents(1L, 7L).calendarIntegrated)
    }

    @Test
    fun `가까운 일정은 오늘 0시부터 찾고 연동이나 동의가 없으면 조회하지 않는다`() {
        val today = LocalDate.of(2026, 12, 18).atStartOfDay(zone)
        val event = CalendarEvent(memberId = 1L, title = "치과", startAt = today.toInstant(), endAt = today.plusHours(1).toInstant(), id = 3L)
        given(settingRepository.findByMemberId(1L)).willReturn(CalendarSyncSetting(memberId = 1L, enabled = true))
        given(consentService.isAgreed(1L, ConsentType.CALENDAR_INTEGRATION)).willReturn(true, false)
        given(
            eventRepository.findTop50ByMemberIdAndSourceInAndEndAtAfterAndStartAtBeforeOrderByStartAtAsc(
                1L,
                CalendarEventSource.entries,
                today.toInstant(),
                today.plusDays(7).toInstant(),
            ),
        ).willReturn(listOf(event))

        assertEquals(listOf("치과"), service.getUpcomingEvents(1L, 7L).events.map { it.title })
        assertEquals(UpcomingEventsResDto(calendarIntegrated = false, events = emptyList()), service.getUpcomingEvents(1L, 7L))
        assertEquals(false, service.getUpcomingEvents(2L, 7L).calendarIntegrated)
    }

    @Test
    fun `설정 행이 없는 회원이 처음 저장하면 upsert로 행을 만든 뒤 값을 채운다`() {
        val createdRow = CalendarSyncSetting(memberId = 1L, id = 10L)
        given(settingRepository.findByMemberId(1L)).willReturn(null, createdRow)
        given(settingRepository.save(createdRow)).willReturn(createdRow)

        val res = service.updateSetting(1L, UpdateCalendarSettingReqDto(enabled = false, regionCode = "11B10101"))

        verify(settingRepository).insertDefaultIfAbsent(1L)
        assertFalse(res.enabled)
        assertEquals("11B10101", res.regionCode)
    }

    @Test
    fun `설정 행이 이미 있으면 upsert 없이 그대로 갱신한다`() {
        val existing = CalendarSyncSetting(memberId = 1L, id = 10L)
        given(settingRepository.findByMemberId(1L)).willReturn(existing)
        given(settingRepository.save(existing)).willReturn(existing)

        service.updateSetting(1L, UpdateCalendarSettingReqDto(enabled = false, regionCode = null))

        verify(settingRepository, never()).insertDefaultIfAbsent(anyLong())
    }

    @Test
    fun `기간으로 찾은 일정도 동의를 철회하거나 다른 회원이면 조회하지 않는다`() {
        val from = Instant.parse("2026-12-31T15:00:00Z")
        val to = Instant.parse("2027-01-31T15:00:00Z")
        val event = CalendarEvent(memberId = 1L, title = "치과", startAt = from, endAt = from, id = 3L)
        given(settingRepository.findByMemberId(1L)).willReturn(CalendarSyncSetting(memberId = 1L, enabled = true))
        given(consentService.isAgreed(1L, ConsentType.CALENDAR_INTEGRATION)).willReturn(true, false)
        given(
            eventRepository.findAllByMemberIdAndSourceInAndStartAtGreaterThanEqualAndStartAtLessThanOrderByStartAtAsc(
                1L,
                CalendarEventSource.entries,
                from,
                to,
            ),
        ).willReturn(listOf(event))

        assertEquals(listOf("치과"), service.findEvents(1L, from, to)?.map { it.title })
        assertNull(service.findEvents(1L, from, to))
        assertNull(service.findEvents(2L, from, to))
        verify(eventRepository).findAllByMemberIdAndSourceInAndStartAtGreaterThanEqualAndStartAtLessThanOrderByStartAtAsc(
            1L,
            CalendarEventSource.entries,
            from,
            to,
        )
    }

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
            eventRepository.findOverlapping(memberId, monthStart, nextMonthStart, CalendarEventSource.entries),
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
    fun `캘린더 연동이 꺼져 있으면 휴대폰 일정은 조회하지 않고 직접 적은 일정과 집안일만 돌려준다`() {
        val memberId = 1L
        val monthStart = LocalDate.of(2026, 12, 1).atStartOfDay(zone).toInstant()
        val nextMonthStart = LocalDate.of(2027, 1, 1).atStartOfDay(zone).toInstant()

        given(settingRepository.findByMemberId(memberId)).willReturn(CalendarSyncSetting(memberId = memberId, enabled = false))
        given(consentService.isAgreed(memberId, ConsentType.CALENDAR_INTEGRATION)).willReturn(true)
        given(eventRepository.findOverlapping(memberId, monthStart, nextMonthStart, listOf(CalendarEventSource.MANUAL)))
            .willReturn(listOf(manualEvent(id = 7L, start = Instant.parse("2026-12-10T10:00:00Z"))))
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
        assertEquals(listOf(7L), res.days[0].events.map { it.id })
        assertEquals(listOf("분리수거"), res.days[0].chores.map { it.title })
        verify(eventRepository, never()).findOverlapping(memberId, monthStart, nextMonthStart, CalendarEventSource.entries)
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

    @Test
    fun `같은 externalId로 두 번 전달하면 행은 1개만 유지되고 제목과 시간이 갱신된다`() {
        val memberId = 1L
        val store = mutableListOf<CalendarEvent>()
        var nextId = 1L
        stubStatefulEventStore(store) { nextId++ }
        given(settingRepository.findByMemberId(memberId)).willReturn(CalendarSyncSetting(memberId = memberId, enabled = true))

        val firstStart = Instant.parse("2026-12-21T10:00:00Z")
        val firstEnd = Instant.parse("2026-12-21T11:00:00Z")
        val first =
            service.addEvent(
                memberId,
                CreateCalendarEventReqDto(
                    title = "엄마 만나기",
                    startAt = firstStart,
                    endAt = firstEnd,
                    externalId = "ios-event-100",
                ),
            )

        val updatedStart = Instant.parse("2026-12-21T10:30:00Z")
        val updatedEnd = Instant.parse("2026-12-21T12:00:00Z")
        val second =
            service.addEvent(
                memberId,
                CreateCalendarEventReqDto(
                    title = "엄마와 저녁",
                    startAt = updatedStart,
                    endAt = updatedEnd,
                    externalId = "ios-event-100",
                ),
            )

        assertEquals(1, store.size)
        assertEquals(first.id, second.id)
        assertEquals("엄마와 저녁", second.title)
        assertEquals(updatedStart, second.startAt)
        assertEquals(updatedEnd, second.endAt)
        assertEquals("ios-event-100", second.externalId)
    }

    @Test
    fun `externalId 없이 두 번 전달하면 서로 다른 행 2개가 생성된다`() {
        val memberId = 1L
        val store = mutableListOf<CalendarEvent>()
        var nextId = 1L
        stubStatefulEventStore(store) { nextId++ }
        given(settingRepository.findByMemberId(memberId)).willReturn(CalendarSyncSetting(memberId = memberId, enabled = true))

        val start = Instant.parse("2026-12-21T10:00:00Z")
        val end = Instant.parse("2026-12-21T11:00:00Z")
        val first = service.addEvent(memberId, CreateCalendarEventReqDto(title = "장보기", startAt = start, endAt = end))
        val second = service.addEvent(memberId, CreateCalendarEventReqDto(title = "장보기", startAt = start, endAt = end))

        assertEquals(2, store.size)
        assertEquals(1L, first.id)
        assertEquals(2L, second.id)
        assertNull(first.externalId)
        assertNull(second.externalId)
    }

    @Test
    fun `공백 externalId는 없는 것으로 취급해 새로 생성한다`() {
        val memberId = 1L
        val store = mutableListOf<CalendarEvent>()
        var nextId = 1L
        stubStatefulEventStore(store) { nextId++ }
        given(settingRepository.findByMemberId(memberId)).willReturn(CalendarSyncSetting(memberId = memberId, enabled = true))

        val start = Instant.parse("2026-12-21T10:00:00Z")
        val end = Instant.parse("2026-12-21T11:00:00Z")
        val first = service.addEvent(memberId, CreateCalendarEventReqDto(title = "일정", startAt = start, endAt = end, externalId = "   "))
        val second = service.addEvent(memberId, CreateCalendarEventReqDto(title = "일정", startAt = start, endAt = end, externalId = ""))

        assertEquals(2, store.size)
        assertNull(first.externalId)
        assertNull(second.externalId)
    }

    @Test
    fun `본인 일정 삭제에 성공한다`() {
        val memberId = 1L
        val event =
            CalendarEvent(
                id = 10L,
                memberId = memberId,
                title = "치과 예약",
                startAt = Instant.parse("2026-12-21T05:00:00Z"),
                endAt = Instant.parse("2026-12-21T06:00:00Z"),
            )
        given(eventRepository.findByIdAndMemberId(10L, memberId)).willReturn(event)

        service.deleteEvent(memberId, 10L)

        verify(eventRepository).delete(event)
    }

    @Test
    fun `없는 일정이나 다른 회원의 일정을 삭제하면 404 예외를 던진다`() {
        given(eventRepository.findByIdAndMemberId(999L, 1L)).willReturn(null)
        given(eventRepository.findByIdAndMemberId(10L, 2L)).willReturn(null)

        val missingEx =
            assertFailsWith<ExpectedException> {
                service.deleteEvent(1L, 999L)
            }
        assertEquals(HttpStatus.NOT_FOUND, missingEx.status)

        val otherMemberEx =
            assertFailsWith<ExpectedException> {
                service.deleteEvent(2L, 10L)
            }
        assertEquals(HttpStatus.NOT_FOUND, otherMemberEx.status)
        verify(eventRepository, never()).delete(any())
    }

    @Test
    fun `연동을 끄면 휴대폰에서 온 일정만 지운다`() {
        given(settingRepository.findByMemberId(1L)).willReturn(CalendarSyncSetting(memberId = 1L, enabled = true))
        given(settingRepository.save(any(CalendarSyncSetting::class.java))).willAnswer { it.getArgument(0) }

        service.updateSetting(1L, UpdateCalendarSettingReqDto(enabled = false, regionCode = "11"))

        verify(eventRepository).deleteAllByMemberIdAndSource(1L, CalendarEventSource.DEVICE)
        verify(eventRepository, never()).deleteAllByMemberIdAndSource(1L, CalendarEventSource.MANUAL)
    }

    @Test
    fun `연동하지 않아도 직접 적은 일정은 장소와 함께 저장한다`() {
        val store = mutableListOf<CalendarEvent>()
        stubStatefulEventStore(store) { 1L }

        val saved =
            service.addEvent(
                1L,
                CreateCalendarEventReqDto(
                    title = "제주 여행",
                    startAt = Instant.parse("2026-12-24T15:00:00Z"),
                    endAt = Instant.parse("2026-12-27T15:00:00Z"),
                    allDay = true,
                    location = " 제주 공항 ",
                ),
            )

        assertEquals(CalendarEventSource.MANUAL, saved.source)
        assertEquals("제주 공항", saved.location)
        assertTrue(saved.allDay)
        assertEquals(CalendarEventSource.MANUAL, store.single().source)
        verify(consentService, never()).requireAgreed(1L, ConsentType.CALENDAR_INTEGRATION)
    }

    @Test
    fun `휴대폰 일정은 연동과 동의가 있어야 받고 장소는 저장하지 않는다`() {
        val store = mutableListOf<CalendarEvent>()
        stubStatefulEventStore(store) { 1L }
        val start = Instant.parse("2026-12-24T01:00:00Z")
        val req = CreateCalendarEventReqDto("회의", start, start.plusSeconds(3600), externalId = "ios-1", location = "강남역")

        assertEquals(HttpStatus.FORBIDDEN, assertFailsWith<ExpectedException> { service.addEvent(1L, req) }.status)

        given(settingRepository.findByMemberId(1L)).willReturn(CalendarSyncSetting(memberId = 1L, enabled = true))
        willThrow(ExpectedException("동의가 필요합니다.", HttpStatus.FORBIDDEN))
            .willDoNothing()
            .given(consentService)
            .requireAgreed(1L, ConsentType.CALENDAR_INTEGRATION)
        assertEquals(HttpStatus.FORBIDDEN, assertFailsWith<ExpectedException> { service.addEvent(1L, req) }.status)
        assertEquals(emptyList(), store)

        repeat(2) {
            val saved = service.addEvent(1L, req)
            assertEquals(CalendarEventSource.DEVICE, saved.source)
            assertNull(saved.location)
        }
        assertNull(store.single().location)
    }

    @Test
    fun `직접 적은 일정은 종료가 시작보다 앞서면 추가도 수정도 할 수 없다`() {
        val start = Instant.parse("2026-12-24T01:00:00Z")
        given(eventRepository.findByIdAndMemberId(5L, 1L)).willReturn(manualEvent(5L, start))

        val add =
            assertFailsWith<ExpectedException> { service.addEvent(1L, CreateCalendarEventReqDto("장보기", start, start.minusSeconds(1))) }
        val update =
            assertFailsWith<ExpectedException> {
                service.updateEvent(
                    1L,
                    5L,
                    UpdateCalendarEventReqDto("장보기", start, start.minusSeconds(1)),
                )
            }

        assertEquals(listOf(HttpStatus.BAD_REQUEST, HttpStatus.BAD_REQUEST), listOf(add.status, update.status))
        verify(eventRepository, never()).save(any(CalendarEvent::class.java))
    }

    @Test
    fun `수정하면 보낸 값으로 모두 바꾸고 출처를 모르던 예전 일정은 직접 적은 일정이 된다`() {
        val start = Instant.parse("2026-12-24T01:00:00Z")
        val legacy = CalendarEvent(id = 5L, memberId = 1L, title = "치과", startAt = start, endAt = start)
        assertEquals(CalendarEventSource.DEVICE, legacy.source)
        given(eventRepository.findByIdAndMemberId(5L, 1L)).willReturn(legacy)

        val newStart = start.plusSeconds(86_400)
        val updated =
            service.updateEvent(1L, 5L, UpdateCalendarEventReqDto("치과 검진", newStart, newStart.plusSeconds(3600), location = "강남역"))

        assertEquals(
            CalendarEventResDto(5L, "치과 검진", newStart, newStart.plusSeconds(3600), location = "강남역", source = CalendarEventSource.MANUAL),
            updated,
        )
        assertNull(service.updateEvent(1L, 5L, UpdateCalendarEventReqDto("치과", start, start, location = " ")).location)
    }

    @Test
    fun `다른 회원의 일정이나 휴대폰 일정은 수정할 수 없다`() {
        val start = Instant.parse("2026-12-24T01:00:00Z")
        val phone = CalendarEvent(id = 5L, memberId = 1L, title = "회의", startAt = start, endAt = start, externalId = "ios-1")
        given(eventRepository.findByIdAndMemberId(5L, 1L)).willReturn(phone)
        val req = UpdateCalendarEventReqDto("바꿈", start, start)

        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.updateEvent(2L, 5L, req) }.status)
        assertEquals(HttpStatus.CONFLICT, assertFailsWith<ExpectedException> { service.updateEvent(1L, 5L, req) }.status)
        assertEquals("회의", phone.title)
    }

    @Test
    fun `동의를 철회하면 오늘 조회에 직접 적은 일정만 남고 AI가 쓰는 조회에는 아무 일정도 나오지 않는다`() {
        val start = LocalDate.of(2026, 12, 18).atStartOfDay(zone).toInstant()
        val end = LocalDate.of(2026, 12, 19).atStartOfDay(zone).toInstant()
        given(settingRepository.findByMemberId(1L)).willReturn(CalendarSyncSetting(memberId = 1L, enabled = true))
        given(consentService.isAgreed(1L, ConsentType.CALENDAR_INTEGRATION)).willReturn(false)
        given(
            eventRepository.findOverlapping(1L, start, end, listOf(CalendarEventSource.MANUAL)),
        ).willReturn(listOf(manualEvent(7L, start)))

        val today = service.getToday(1L)

        assertFalse(today.calendarIntegrated)
        assertEquals(listOf(7L), today.events.map { it.id })
        assertNull(service.getTodayEvents(1L))
        assertEquals(emptyList(), service.getUpcomingEvents(1L, 7L).events)
        assertNull(service.findEvents(1L, start, end))
    }

    @Test
    fun `기간의 일정은 한국 시간 자정부터 자정까지 찾고 동의를 철회하거나 다른 회원이면 휴대폰 일정을 빼고 찾는다`() {
        val from = Instant.parse("2026-12-23T15:00:00Z")
        val toExclusive = Instant.parse("2026-12-25T15:00:00Z")
        val phone = CalendarEvent(id = 8L, memberId = 1L, title = "회의", startAt = from, endAt = from, externalId = "ios-1")
        given(settingRepository.findByMemberId(1L)).willReturn(CalendarSyncSetting(memberId = 1L, enabled = true))
        given(consentService.isAgreed(1L, ConsentType.CALENDAR_INTEGRATION)).willReturn(true, false)
        given(eventRepository.findOverlapping(1L, from, toExclusive, CalendarEventSource.entries))
            .willReturn(listOf(manualEvent(7L, from), phone))
        given(eventRepository.findOverlapping(1L, from, toExclusive, listOf(CalendarEventSource.MANUAL)))
            .willReturn(listOf(manualEvent(7L, from)))

        fun find(memberId: Long) = service.findVisibleEvents(memberId, LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 26)).map { it.id }

        assertEquals(listOf(7L, 8L), find(1L))
        assertEquals(listOf(7L), find(1L))
        assertEquals(emptyList(), find(2L))
        verify(eventRepository).findOverlapping(2L, from, toExclusive, listOf(CalendarEventSource.MANUAL))
    }

    @Test
    fun `여러 번 완료해도 처음 시각을 지키고 취소도 여러 번 할 수 있으며 다른 회원의 일정은 404다`() {
        val first = Instant.parse("2026-12-18T01:00:00Z")
        val event = manualEvent(7L, first)
        given(eventRepository.findByIdAndMemberId(7L, 1L)).willReturn(event)

        assertEquals(first, service.changeCompletion(1L, 7L, first).completedAt)
        assertEquals(first, service.changeCompletion(1L, 7L, first.plusSeconds(60)).completedAt)
        assertEquals(
            HttpStatus.NOT_FOUND,
            assertFailsWith<ExpectedException> { service.changeCompletion(2L, 7L, null) }.status,
        )
        assertEquals(first, event.completedAt)
        repeat(2) { assertNull(service.changeCompletion(1L, 7L, null).completedAt) }
    }

    @Test
    fun `휴대폰 일정도 완료하지만 연동을 끄거나 동의를 철회하면 목록처럼 없는 것으로 본다`() {
        val start = Instant.parse("2026-12-18T01:00:00Z")
        val phone = CalendarEvent(id = 8L, memberId = 1L, title = "회의", startAt = start, endAt = start, externalId = "ios-1")
        given(eventRepository.findByIdAndMemberId(8L, 1L)).willReturn(phone)
        val setting = CalendarSyncSetting(memberId = 1L, enabled = true)
        given(settingRepository.findByMemberId(1L)).willReturn(setting)
        given(consentService.isAgreed(1L, ConsentType.CALENDAR_INTEGRATION)).willReturn(true, false, true)

        fun assertHidden() =
            assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.changeCompletion(1L, 8L, null) }.status)

        assertEquals(start, service.changeCompletion(1L, 8L, start).completedAt)
        assertHidden()
        setting.enabled = false
        assertHidden()
        assertEquals(start, phone.completedAt)
    }

    @Test
    fun `다시 동기화해도 완료가 남고 완료한 날보다 뒤로 옮겼을 때만 지운다`() {
        val store = mutableListOf<CalendarEvent>()
        stubStatefulEventStore(store) { 1L }
        given(settingRepository.findByMemberId(1L)).willReturn(CalendarSyncSetting(memberId = 1L, enabled = true))
        given(consentService.isAgreed(1L, ConsentType.CALENDAR_INTEGRATION)).willReturn(true)
        val completedAt = Instant.parse("2026-12-18T01:00:00Z")

        fun sync(
            startAt: String,
            title: String = "치과",
        ) = Instant.parse(startAt).let {
            service.addEvent(1L, CreateCalendarEventReqDto(title, it, it.plusSeconds(3600), externalId = "ios-1")).completedAt
        }

        sync("2026-12-18T00:00:00Z")
        store.single().completedAt = completedAt
        assertEquals(completedAt, sync("2026-12-18T00:00:00Z"))
        assertEquals(completedAt, sync("2026-12-18T05:00:00Z", title = "치과 검진"))
        // 한국 시간으로 17일이다. 완료한 날보다 앞이면 날짜를 바로잡은 것으로 본다.
        assertEquals(completedAt, sync("2026-12-16T15:00:00Z"))
        assertNull(sync("2026-12-18T15:00:00Z"))
    }

    @Test
    fun `앞당겨 완료한 일정은 날짜를 옮기지 않으면 완료가 남고 다시 앞날로 옮기면 지운다`() {
        val event = manualEvent(7L, Instant.parse("2026-12-24T01:00:00Z")).apply { completedAt = Instant.parse("2026-12-18T01:00:00Z") }
        given(eventRepository.findByIdAndMemberId(7L, 1L)).willReturn(event)

        fun move(startAt: String) =
            Instant.parse(startAt).let { service.updateEvent(1L, 7L, UpdateCalendarEventReqDto("장보기", it, it)).completedAt }

        assertEquals(event.completedAt, move("2026-12-24T05:00:00Z"))
        assertNull(move("2026-12-23T05:00:00Z"))
    }

    private fun manualEvent(
        id: Long,
        start: Instant,
    ) = CalendarEvent(
        id = id,
        memberId = 1L,
        title = "장보기",
        startAt = start,
        endAt = start.plusSeconds(3600),
        source = CalendarEventSource.MANUAL,
    )

    private fun stubStatefulEventStore(
        store: MutableList<CalendarEvent>,
        idGenerator: () -> Long,
    ) {
        given(eventRepository.findByMemberIdAndExternalId(anyLong(), anyString())).willAnswer { invocation ->
            val memberId = invocation.getArgument<Long>(0)
            val externalId = invocation.getArgument<String>(1)
            store.firstOrNull { it.memberId == memberId && it.externalId == externalId }
        }
        given(eventRepository.save(any(CalendarEvent::class.java))).willAnswer { invocation ->
            val entity = invocation.getArgument<CalendarEvent>(0)
            if (entity.id == null) {
                val persisted =
                    CalendarEvent(
                        id = idGenerator(),
                        memberId = entity.memberId,
                        title = entity.title,
                        startAt = entity.startAt,
                        endAt = entity.endAt,
                        externalId = entity.externalId,
                        allDay = entity.allDay,
                        location = entity.location,
                        source = entity.source,
                        createdAt = entity.createdAt,
                        completedAt = entity.completedAt,
                    )
                store.add(persisted)
                persisted
            } else {
                val index = store.indexOfFirst { it.id == entity.id }
                if (index >= 0) {
                    store[index] = entity
                } else {
                    store.add(entity)
                }
                entity
            }
        }
    }

    @Test
    fun `지원 날씨 지역 목록은 서울 마포구와 경기 성남시와 광역시 구군과 시도를 포함한다`() {
        val regions = service.listWeatherRegions()

        assertTrue(regions.contains(WeatherRegionResDto(code = "서울 마포구", sido = "서울", name = "마포구")))
        assertTrue(regions.contains(WeatherRegionResDto(code = "경기 성남시", sido = "경기", name = "성남시")))
        assertTrue(regions.contains(WeatherRegionResDto(code = "부산 해운대구", sido = "부산", name = "해운대구")))
        assertTrue(regions.contains(WeatherRegionResDto(code = "강원", sido = "강원", name = "전체")))
    }

    @Test
    fun `오늘 일정만 조회하면 날씨 제공자를 부르지 않고 연동이 꺼져 있으면 비어 있다`() {
        val start = LocalDate.of(2026, 12, 18).atStartOfDay(zone).toInstant()
        val end = LocalDate.of(2026, 12, 19).atStartOfDay(zone).toInstant()
        given(consentService.isAgreed(1L, ConsentType.CALENDAR_INTEGRATION)).willReturn(true)
        given(eventRepository.findOverlapping(1L, start, end, CalendarEventSource.entries))
            .willReturn(listOf(CalendarEvent(id = 10L, memberId = 1L, title = "치과", startAt = start, endAt = end)))

        given(settingRepository.findByMemberId(1L)).willReturn(CalendarSyncSetting(memberId = 1L, enabled = true, regionCode = "11"))
        assertEquals(listOf("치과"), service.getTodayEvents(1L)?.map { it.title })

        given(settingRepository.findByMemberId(1L)).willReturn(CalendarSyncSetting(memberId = 1L, enabled = false, regionCode = "11"))
        assertNull(service.getTodayEvents(1L))
        verify(weatherProvider, never()).getForecast(anyString())
    }

    @Test
    fun `일정 시작 시각은 연동과 동의가 모두 있을 때만 읽는다`() {
        val from = Instant.parse("2026-12-17T15:00:00Z")
        val to = Instant.parse("2026-12-19T15:00:00Z")
        given(eventRepository.findStartTimes(1L, from, to)).willReturn(listOf(from))

        given(settingRepository.findByMemberId(1L)).willReturn(CalendarSyncSetting(memberId = 1L, enabled = false))
        given(consentService.isAgreed(1L, ConsentType.CALENDAR_INTEGRATION)).willReturn(true)
        assertNull(service.findEventStartTimes(1L, from, to))

        given(settingRepository.findByMemberId(1L)).willReturn(CalendarSyncSetting(memberId = 1L, enabled = true))
        given(consentService.isAgreed(1L, ConsentType.CALENDAR_INTEGRATION)).willReturn(false)
        assertNull(service.findEventStartTimes(1L, from, to))
        verify(eventRepository, never()).findStartTimes(1L, from, to)

        given(consentService.isAgreed(1L, ConsentType.CALENDAR_INTEGRATION)).willReturn(true)
        assertEquals(listOf(from), service.findEventStartTimes(1L, from, to))
    }

    @Test
    fun `오늘 조회는 트랜잭션 없이 날씨 제공자를 부른다`() {
        val txStates = mutableListOf<TxState>()
        given(settingRepository.findByMemberId(1L)).willReturn(CalendarSyncSetting(memberId = 1L, regionCode = "11"))
        given(weatherProvider.getForecast("11")).willAnswer {
            txStates += currentTxState()
            null
        }

        transactionalProxy<CalendarService>(service, InMemoryTransactionManager()).getToday(1L)

        assertEquals(listOf(TxState.NONE), txStates)
    }
}
