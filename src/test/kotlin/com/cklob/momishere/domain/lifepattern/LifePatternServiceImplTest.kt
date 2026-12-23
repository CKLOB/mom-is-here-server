package com.cklob.momishere.domain.lifepattern

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.pattern.ActivityCompletion
import com.cklob.momishere.domain.pattern.ActivityCompletionRepository
import com.cklob.momishere.domain.pattern.ActivityPattern
import com.cklob.momishere.domain.pattern.ActivityPatternRepository
import com.cklob.momishere.domain.pattern.ActivityPostponement
import com.cklob.momishere.domain.pattern.ActivityPostponementRepository
import com.cklob.momishere.domain.pattern.CycleSource
import com.cklob.momishere.domain.pattern.PatternAnalysisSetting
import com.cklob.momishere.domain.pattern.PatternAnalysisSettingRepository
import com.cklob.momishere.domain.pattern.PatternServiceImpl
import com.cklob.momishere.domain.routine.RoutineCategory
import com.cklob.momishere.domain.routine.RoutineCount
import com.cklob.momishere.domain.routine.RoutineServiceImpl
import com.cklob.momishere.domain.routine.RoutineTask
import com.cklob.momishere.domain.routine.RoutineTaskRepository
import com.cklob.momishere.domain.routine.activityKeyFor
import com.cklob.momishere.domain.shopping.RepurchaseCandidate
import com.cklob.momishere.domain.shopping.ShoppingService
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.BDDMockito.given
import org.mockito.Mockito.any
import org.mockito.Mockito.anyBoolean
import org.mockito.Mockito.anyCollection
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.http.HttpStatus
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Optional
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 지금은 2026-12-23(수) 10:00이다. */
class LifePatternServiceImplTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val clock = Clock.fixed(at("2026-12-23T10:00"), zone)
    private val routineRepository = mock(RoutineTaskRepository::class.java)
    private val patternRepository = mock(ActivityPatternRepository::class.java)
    private val completionRepository = mock(ActivityCompletionRepository::class.java)
    private val postponementRepository = mock(ActivityPostponementRepository::class.java)
    private val settingRepository = mock(PatternAnalysisSettingRepository::class.java)
    private val calendarService = mock(CalendarService::class.java)
    private val memberService = mock(MemberService::class.java)
    private val shoppingService = mock(ShoppingService::class.java)
    private val patternService =
        PatternServiceImpl(patternRepository, completionRepository, postponementRepository, settingRepository, clock)
    private val routineService = RoutineServiceImpl(routineRepository, patternService)
    private val service =
        LifePatternServiceImpl(
            routineService,
            patternService,
            calendarService,
            memberService,
            shoppingService,
            settingRepository,
            clock,
        )

    private val routines = mutableListOf<RoutineTask>()
    private val patterns = mutableListOf<ActivityPattern>()
    private val completions = mutableListOf<ActivityCompletion>()
    private val postponements = mutableListOf<ActivityPostponement>()
    private val settings = mutableMapOf<Long, PatternAnalysisSetting>()

    /** DB처럼 회원과 키로 걸러 돌려준다. */
    @BeforeTest
    fun setUp() {
        given(memberService.findLanguage(anyLong())).willReturn(MemberLanguage.KO)
        // 캘린더를 연동하지 않은 회원이 기본이다.
        given(
            calendarService.findEventStartTimes(
                anyLong(),
                any(Instant::class.java) ?: Instant.EPOCH,
                any(Instant::class.java) ?: Instant.EPOCH,
            ),
        ).willReturn(null)
        given(routineRepository.findAllByMemberId(anyLong())).willAnswer { call -> routines.filter { it.memberId == call.getArgument(0) } }
        given(routineRepository.findById(anyLong())).willAnswer { call ->
            Optional.ofNullable(routines.find { it.id == call.getArgument<Long>(0) })
        }
        given(patternRepository.save(any(ActivityPattern::class.java))).willAnswer { it.getArgument(0) }
        given(patternRepository.findByMemberIdAndActivityKey(anyLong(), anyString())).willAnswer { call ->
            patterns.find { it.memberId == call.getArgument<Long>(0) && it.activityKey == call.getArgument<String>(1) }
        }
        given(patternRepository.findAllByMemberIdAndActivityKeyIn(anyLong(), anyCollection())).willAnswer { call ->
            patterns.filter { it.memberId == call.getArgument<Long>(0) && it.activityKey in call.getArgument<Collection<String>>(1) }
        }
        given(completionRepository.findRecent(anyLong(), anyCollection(), anyInt())).willAnswer { call ->
            completions.filter { it.memberId == call.getArgument<Long>(0) && it.activityKey in call.getArgument<Collection<String>>(1) }
        }
        given(
            completionRepository.findAllByMemberIdAndCompletedAtGreaterThanEqualAndCompletedAtLessThanEqual(
                anyLong(),
                any(Instant::class.java) ?: Instant.EPOCH,
                any(Instant::class.java) ?: Instant.EPOCH,
            ),
        ).willAnswer { call ->
            completions.filter {
                it.memberId == call.getArgument<Long>(0) &&
                    it.completedAt in call.getArgument<Instant>(1)..call.getArgument<Instant>(2)
            }
        }
        given(postponementRepository.save(any(ActivityPostponement::class.java))).willAnswer { call ->
            call.getArgument<ActivityPostponement>(0).also { postponements += it }
        }
        given(
            postponementRepository.findAllByMemberIdAndActivityKeyInAndPostponedAtGreaterThanEqual(
                anyLong(),
                anyCollection(),
                any(Instant::class.java) ?: Instant.EPOCH,
            ),
        ).willAnswer { call ->
            postponements.filter { it.memberId == call.getArgument<Long>(0) && it.activityKey in call.getArgument<Collection<String>>(1) }
        }
        given(postponementRepository.deleteAllByMemberId(anyLong())).willAnswer { call ->
            postponements.removeAll { it.memberId == call.getArgument<Long>(0) }
        }
        given(settingRepository.findByMemberId(anyLong())).willAnswer { settings[it.getArgument<Long>(0)] }
        given(settingRepository.saveEnabled(anyLong(), anyBoolean())).willAnswer { call ->
            val memberId = call.getArgument<Long>(0)
            settings[memberId] = PatternAnalysisSetting(memberId, call.getArgument(1), settings[memberId]?.busyDayAnsweredOn)
            1
        }
        given(settingRepository.saveBusyDayAnsweredOn(anyLong(), any(LocalDate::class.java) ?: LocalDate.EPOCH)).willAnswer { call ->
            val memberId = call.getArgument<Long>(0)
            settings[memberId] = PatternAnalysisSetting(memberId, settings[memberId]?.enabled ?: true, call.getArgument(1))
            1
        }
    }

    @Test
    fun `이번 주와 지난주 같은 때까지의 완료를 세고 마지막으로 한 날은 뺀다`() {
        givenRoutine(1L, "빨래", createdAt = "2026-12-14T08:00")
        givenRoutine(2L, "청소", createdAt = "2026-12-22T08:00")
        complete(1L, "2026-12-14T07:00", "2026-12-15T09:00", "2026-12-17T09:00", "2026-12-21T09:00", "2026-12-23T09:00")
        // 앱이 만든 직후 보낸 '마지막으로 한 날'이다. 오늘로 고르면 만든 시각과 거의 같다.
        complete(2L, "2026-12-21T08:00", "2026-12-22T08:00")

        val weekly = assertNotNull(service.getLifePattern(MEMBER_ID).weekly)

        assertEquals(AnalysisStatus.READY, weekly.status)
        assertEquals(2, weekly.count)
        assertEquals(1, weekly.lastWeekCount)
        assertEquals(listOf(RoutineCount("빨래", 2)), weekly.routines)
    }

    @Test
    fun `기록이 없으면 부족하다고 알리고 제안하지 않는다`() {
        givenRoutine(1L, "빨래", cycleDays = 7)

        val res = service.getLifePattern(MEMBER_ID)

        assertTrue(res.enabled)
        assertEquals(AnalysisStatus.NOT_ENOUGH_RECORDS, res.weekly?.status)
        assertEquals(
            AnalysisStatus.NOT_ENOUGH_RECORDS,
            res.routines
                .single()
                .habit.status,
        )
        assertEquals(
            AnalysisStatus.NOT_ENOUGH_RECORDS,
            res.routines
                .single()
                .postponement.status,
        )
        assertFalse(res.calendarIntegrated)
        assertNull(res.busyDay)
        assertNull(res.suggestion)
    }

    @Test
    fun `한 번만 할 일은 한 횟수로만 세고 습관과 제안에는 넣지 않는다`() {
        routines += RoutineTask(MEMBER_ID, "세탁소 들르기", RoutineCategory.OTHER, at("2026-12-01T00:00"), 1L)
        patterns += ActivityPattern(MEMBER_ID, activityKeyFor(1L), null, CycleSource.OBSERVED, nextDueAt = at("2026-12-24T18:00"))
        postponeOn(1L, "2026-12-01T09:00", "2026-12-09T09:00", "2026-12-17T09:00")
        complete(1L, "2026-12-21T09:00")
        givenEvents(*BUSY_TOMORROW)

        val res = service.getLifePattern(MEMBER_ID)

        assertEquals(emptyList(), res.routines)
        assertNull(res.suggestion)
        assertEquals(listOf(RoutineCount("세탁소 들르기", 1)), res.weekly?.routines)
    }

    @Test
    fun `자주 미루면 주기를 늘리자고 하고 주기 제안 수락과 거절을 그대로 쓴다`() {
        givenRoutine(1L, "청소", cycleDays = 7)
        postponeOn(1L, "2026-12-01T09:00", "2026-12-09T09:00", "2026-12-17T09:00")

        val suggestion = assertNotNull(service.getLifePattern(MEMBER_ID).suggestion)
        assertEquals(LifeSuggestionType.POSTPONE, suggestion.type)
        assertEquals(7, suggestion.currentCycleDays)
        assertEquals(10, suggestion.suggestedCycleDays)
        assertEquals(3, suggestion.recordCount)
        // 이미 나간 계약인 루틴 응답의 cycleSuggestion은 완료 기록으로 만든 제안만 담는다.
        assertNull(routineService.getRoutine(MEMBER_ID, 1L).cycleSuggestion)

        assertStatus(HttpStatus.CONFLICT) { routineService.acceptCycleSuggestion(MEMBER_ID, 1L, 9) }
        assertEquals(10, routineService.acceptCycleSuggestion(MEMBER_ID, 1L, 10).cycleDays)
        assertNull(service.getLifePattern(MEMBER_ID).suggestion)
    }

    @Test
    fun `미룬 일 제안을 거절하면 주기는 그대로고 다시 제안하지 않는다`() {
        givenRoutine(1L, "청소", cycleDays = 7)
        postponeOn(1L, "2026-12-01T09:00", "2026-12-09T09:00", "2026-12-17T09:00")

        assertEquals(7, routineService.rejectCycleSuggestion(MEMBER_ID, 1L).cycleDays)

        assertNull(service.getLifePattern(MEMBER_ID).suggestion)
        assertStatus(HttpStatus.CONFLICT) { routineService.acceptCycleSuggestion(MEMBER_ID, 1L, 10) }
    }

    @Test
    fun `분리수거는 자주 미뤄도 주기를 늘리자고 하지 않는다`() {
        givenRoutine(1L, "분리수거", cycleDays = 7, category = RoutineCategory.RECYCLING)
        postponeOn(1L, "2026-12-01T09:00", "2026-12-09T09:00", "2026-12-17T09:00")

        val res = service.getLifePattern(MEMBER_ID)

        assertEquals(
            AnalysisStatus.READY,
            res.routines
                .single()
                .postponement.status,
        )
        assertNull(res.suggestion)
        assertStatus(HttpStatus.CONFLICT) { routineService.acceptCycleSuggestion(MEMBER_ID, 1L, 10) }
    }

    @Test
    fun `내일이 바쁘면 다른 제안보다 먼저 내일 할 루틴을 오늘 하자고 한다`() {
        givenRoutine(1L, "청소", cycleDays = 7)
        postponeOn(1L, "2026-12-01T09:00", "2026-12-09T09:00", "2026-12-17T09:00")
        givenRoutine(2L, "빨래", cycleDays = 5, nextDueAt = "2026-12-24T09:00")
        givenEvents("2026-12-23T15:00", *BUSY_TOMORROW)

        val res = service.getLifePattern(MEMBER_ID)

        assertEquals(BusyDayResDto(LocalDate.of(2026, 12, 24), 4, busy = true), res.busyDay)
        assertEquals(LifeSuggestionType.BUSY_DAY, res.suggestion?.type)
        assertEquals(2L, res.suggestion?.routineId)
        assertEquals("내일 일정이 4개예요. 빨래, 오늘 할까요?", res.suggestion?.message)
    }

    @Test
    fun `바쁜 날 제안을 수락하면 하루만 당기고 다시 보내도 그대로다`() {
        givenRoutine(2L, "빨래", cycleDays = 5, nextDueAt = "2026-12-24T09:00")
        givenEvents(*BUSY_TOMORROW)

        assertStatus(HttpStatus.CONFLICT) { service.acceptBusyDay(MEMBER_ID, 3L) }
        repeat(2) { assertNull(service.acceptBusyDay(MEMBER_ID, 2L).suggestion) }

        assertEquals(at("2026-12-23T09:00"), patterns.single().nextDueAt)
    }

    @Test
    fun `바쁜 날 제안을 거절하면 예정일은 그대로고 오늘은 다시 제안하지 않는다`() {
        givenRoutine(2L, "빨래", cycleDays = 5, nextDueAt = "2026-12-24T09:00")
        givenEvents(*BUSY_TOMORROW)

        assertNull(service.rejectBusyDay(MEMBER_ID).suggestion)

        assertNull(service.getLifePattern(MEMBER_ID).suggestion)
        assertEquals(at("2026-12-24T09:00"), patterns.single().nextDueAt)
    }

    @Test
    fun `오늘도 내일만큼 바쁘거나 날짜가 정해진 루틴이면 당기자고 하지 않는다`() {
        givenRoutine(1L, "분리수거", cycleDays = 7, nextDueAt = "2026-12-24T09:00", category = RoutineCategory.RECYCLING)
        givenRoutine(2L, "물 주기", weekdays = setOf(DayOfWeek.THURSDAY), nextDueAt = "2026-12-24T18:00")
        givenRoutine(3L, "설거지", cycleDays = 1, nextDueAt = "2026-12-24T09:00")
        givenEvents(*BUSY_TOMORROW)
        assertNull(service.getLifePattern(MEMBER_ID).suggestion)

        givenRoutine(4L, "빨래", cycleDays = 5, nextDueAt = "2026-12-24T09:00")
        givenEvents("2026-12-23T11:00", "2026-12-23T12:00", "2026-12-23T13:00", "2026-12-23T14:00", *BUSY_TOMORROW)
        assertNull(service.getLifePattern(MEMBER_ID).suggestion)
    }

    @Test
    fun `분석을 끄면 미룬 기록을 지우고 분석과 주기 제안을 멈춘다`() {
        givenRoutine(1L, "빨래", cycleDays = 7)
        complete(1L, "2026-12-07T09:00", "2026-12-12T09:00", "2026-12-17T09:00", "2026-12-22T09:00")
        assertEquals(LifeSuggestionType.CYCLE, service.getLifePattern(MEMBER_ID).suggestion?.type)
        routineService.postponeRoutine(MEMBER_ID, 1L, 1)
        assertEquals(1, postponements.size)

        assertEquals(LifePatternResDto(enabled = false), service.updateSetting(MEMBER_ID, enabled = false))

        assertTrue(postponements.isEmpty())
        routineService.postponeRoutine(MEMBER_ID, 1L, 1)
        assertTrue(postponements.isEmpty())
        val routine = routineService.getRoutine(MEMBER_ID, 1L)
        assertNull(routine.cycleSuggestion)
        assertNull(routine.recordedCycleDays)

        assertEquals(LifeSuggestionType.CYCLE, service.updateSetting(MEMBER_ID, enabled = true).suggestion?.type)
    }

    @Test
    fun `분석을 껐으면 일정과 루틴, 구매 기록을 읽지 않고 다시 살 때 제안에도 답하지 않는다`() {
        settings[MEMBER_ID] = PatternAnalysisSetting(MEMBER_ID, enabled = false)

        service.getLifePattern(MEMBER_ID)

        assertStatus(HttpStatus.CONFLICT) { service.acceptRepurchase(MEMBER_ID, 7L) }
        assertEquals(LifePatternResDto(enabled = false), service.rejectRepurchase(MEMBER_ID, 7L))
        verifyNoInteractions(calendarService, routineRepository, shoppingService)
    }

    @Test
    fun `다른 회원의 기록은 섞이지 않고 다른 회원의 루틴은 당길 수 없다`() {
        givenRoutine(2L, "빨래", cycleDays = 5, nextDueAt = "2026-12-24T09:00")
        givenEvents(*BUSY_TOMORROW)
        given(calendarService.findEventStartTimes(OTHER_MEMBER_ID, TODAY_START, DAY_AFTER_TOMORROW))
            .willReturn(BUSY_TOMORROW.map(::at))

        assertEquals(emptyList(), service.getLifePattern(OTHER_MEMBER_ID).routines)
        assertStatus(HttpStatus.CONFLICT) { service.acceptBusyDay(OTHER_MEMBER_ID, 2L) }
        assertStatus(HttpStatus.FORBIDDEN) { routineService.advanceRoutine(OTHER_MEMBER_ID, 2L, 1) }
        assertEquals(at("2026-12-24T09:00"), patterns.single().nextDueAt)
    }

    @Test
    fun `다시 살 때는 다른 제안이 없을 때만 근거 수와 함께 하나만 제안한다`() {
        given(shoppingService.listRepurchaseCandidates(MEMBER_ID)).willReturn(
            listOf(RepurchaseCandidate(7L, "휴지", 5, 28, 30), RepurchaseCandidate(8L, "세제", 4, 60, 70)),
        )

        assertEquals(
            LifeSuggestionResDto(
                type = LifeSuggestionType.REPURCHASE,
                message = "휴지, 산 지 30일 됐어요. 장보기에 넣을까요?",
                reason = "최근 구매 5번 기준이에요. 보통 28일마다 샀어요.",
                recordCount = 5,
                purchaseId = 7L,
                itemName = "휴지",
            ),
            service.getLifePattern(MEMBER_ID).suggestion,
        )

        givenRoutine(1L, "청소", cycleDays = 7)
        postponeOn(1L, "2026-12-01T09:00", "2026-12-09T09:00", "2026-12-17T09:00")
        assertEquals(LifeSuggestionType.POSTPONE, service.getLifePattern(MEMBER_ID).suggestion?.type)
    }

    private fun givenRoutine(
        id: Long,
        name: String,
        cycleDays: Int? = null,
        weekdays: Set<DayOfWeek>? = null,
        nextDueAt: String? = null,
        createdAt: String = "2026-01-01T00:00",
        category: RoutineCategory = RoutineCategory.OTHER,
    ) {
        routines += RoutineTask(MEMBER_ID, name, category, at(createdAt), id)
        patterns +=
            ActivityPattern(
                memberId = MEMBER_ID,
                activityKey = activityKeyFor(id),
                cycleDays = cycleDays,
                source = CycleSource.OBSERVED,
                nextDueAt = nextDueAt?.let(::at),
                weekdays = weekdays,
            )
    }

    private fun complete(
        id: Long,
        vararg completedAt: String,
    ) {
        completions += completedAt.map { ActivityCompletion(MEMBER_ID, activityKeyFor(id), at(it)) }
    }

    /** 하루씩 미룬 기록이다. 완료가 없으면 한 번 할 때까지 모두 3일을 미룬 셈이다. */
    private fun postponeOn(
        id: Long,
        vararg postponedAt: String,
    ) {
        postponements += postponedAt.map { ActivityPostponement(MEMBER_ID, activityKeyFor(id), at(it), days = 1) }
    }

    private fun givenEvents(vararg startAt: String) {
        given(calendarService.findEventStartTimes(MEMBER_ID, TODAY_START, DAY_AFTER_TOMORROW)).willReturn(startAt.map(::at))
    }

    private fun at(dateTime: String): Instant = LocalDateTime.parse(dateTime).atZone(ZoneId.of("Asia/Seoul")).toInstant()

    private fun assertStatus(
        status: HttpStatus,
        block: () -> Unit,
    ) = assertEquals(status, assertFailsWith<ExpectedException> { block() }.status)

    private companion object {
        const val MEMBER_ID = 1L
        const val OTHER_MEMBER_ID = 2L
        val TODAY_START: Instant = Instant.parse("2026-12-22T15:00:00Z")
        val DAY_AFTER_TOMORROW: Instant = Instant.parse("2026-12-24T15:00:00Z")
        val BUSY_TOMORROW = arrayOf("2026-12-24T10:00", "2026-12-24T13:00", "2026-12-24T16:00", "2026-12-24T19:00")
    }
}
