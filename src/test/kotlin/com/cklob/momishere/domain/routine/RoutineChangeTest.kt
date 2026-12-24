package com.cklob.momishere.domain.routine

import com.cklob.momishere.domain.pattern.ActivityCompletion
import com.cklob.momishere.domain.pattern.ActivityCompletionRepository
import com.cklob.momishere.domain.pattern.ActivityPattern
import com.cklob.momishere.domain.pattern.ActivityPatternRepository
import com.cklob.momishere.domain.pattern.ActivityPostponementRepository
import com.cklob.momishere.domain.pattern.CycleSource
import com.cklob.momishere.domain.pattern.PatternAnalysisSettingRepository
import com.cklob.momishere.domain.pattern.PatternServiceImpl
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.BDDMockito.given
import org.mockito.BDDMockito.then
import org.mockito.Mockito.any
import org.mockito.Mockito.anyCollection
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 지금은 2026-12-23(수) 10:00이다. */
class RoutineChangeTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val routineRepository = mock(RoutineTaskRepository::class.java)
    private val patternRepository = mock(ActivityPatternRepository::class.java)
    private val completionRepository = mock(ActivityCompletionRepository::class.java)
    private val postponementRepository = mock(ActivityPostponementRepository::class.java)
    private val service = serviceAt("2026-12-23T10:00")

    private val patterns = mutableListOf<ActivityPattern>()
    private val completions = mutableListOf<ActivityCompletion>()

    @BeforeTest
    fun setUp() {
        given(routineRepository.save(any(RoutineTask::class.java))).willAnswer { call ->
            val routine = call.getArgument<RoutineTask>(0)
            RoutineTask(routine.memberId, routine.name, routine.category, CREATED_AT, ROUTINE_ID)
        }
        given(patternRepository.save(any(ActivityPattern::class.java))).willAnswer { call ->
            call.getArgument<ActivityPattern>(0).also { if (it !in patterns) patterns += it }
        }
        given(patternRepository.findAllByMemberIdAndActivityKeyIn(anyLong(), anyCollection())).willAnswer { call ->
            patterns.filter { it.memberId == call.getArgument<Long>(0) && it.activityKey in call.getArgument<Collection<String>>(1) }
        }
        given(patternRepository.findByMemberIdAndActivityKey(anyLong(), anyString())).willAnswer { call ->
            patterns.find { it.memberId == call.getArgument<Long>(0) && it.activityKey == call.getArgument<String>(1) }
        }
        given(completionRepository.save(any(ActivityCompletion::class.java))).willAnswer { call ->
            call.getArgument<ActivityCompletion>(0).also { completions += it }
        }
        given(completionRepository.findRecent(anyLong(), anyCollection(), anyInt())).willAnswer { call ->
            completions
                .filter { it.memberId == call.getArgument<Long>(0) && it.activityKey in call.getArgument<Collection<String>>(1) }
                .sortedByDescending { it.completedAt }
                .take(call.getArgument(2))
        }
    }

    @Test
    fun `요일로 만들면 가장 가까운 요일이 예정일이고 완료하면 다음 요일로 넘어간다`() {
        val created = service.createRoutine(MEMBER_ID, createReq(weekdays = TUESDAY_AND_FRIDAY))

        assertEquals(listOf(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY), created.weekdays)
        assertNull(created.cycleDays)
        assertNull(created.lastCompletedAt)
        assertEquals(CycleSource.OBSERVED, created.source)
        assertEquals(at("2026-12-25T18:00"), created.nextDueAt)

        givenRoutine()
        val completed = serviceAt("2026-12-25T09:00").completeRoutine(MEMBER_ID, ROUTINE_ID, at("2026-12-25T09:00"))

        assertEquals(at("2026-12-29T18:00"), completed.nextDueAt)
    }

    @Test
    fun `오늘이 반복 요일이면 예정 시각 전에는 오늘, 지났으면 다음 요일부터 시작한다`() {
        val req = createReq(weekdays = setOf(DayOfWeek.WEDNESDAY))

        assertEquals(at("2026-12-23T18:00"), service.createRoutine(MEMBER_ID, req).nextDueAt)
        assertEquals(at("2026-12-30T18:00"), serviceAt("2026-12-23T18:00").createRoutine(MEMBER_ID, req).nextDueAt)
    }

    @Test
    fun `지난 완료를 나중에 적어도 요일 예정일이 과거로 돌아가지 않는다`() {
        givenRoutine()
        givenPattern(weekdays = TUESDAY_AND_FRIDAY, nextDueAt = at("2026-12-25T18:00"))

        val res = service.completeRoutine(MEMBER_ID, ROUTINE_ID, at("2026-12-10T09:00"))

        assertEquals(at("2026-12-25T18:00"), res.nextDueAt)
    }

    @Test
    fun `며칠마다와 요일과 한 번 할 날 중 하나만 받는다`() {
        givenRoutine()

        assertStatus(HttpStatus.BAD_REQUEST) { service.createRoutine(MEMBER_ID, createReq()) }
        assertStatus(HttpStatus.BAD_REQUEST) { service.createRoutine(MEMBER_ID, createReq(7, TUESDAY_AND_FRIDAY)) }
        assertStatus(HttpStatus.BAD_REQUEST) { service.createRoutine(MEMBER_ID, createReq(7, dueOn = TOMORROW)) }
        assertStatus(
            HttpStatus.BAD_REQUEST,
        ) { service.createRoutine(MEMBER_ID, createReq(weekdays = TUESDAY_AND_FRIDAY, dueOn = TOMORROW)) }
        assertStatus(HttpStatus.BAD_REQUEST) {
            service.updateRoutine(MEMBER_ID, ROUTINE_ID, UpdateRoutineReqDto(cycleDays = 7, weekdays = TUESDAY_AND_FRIDAY))
        }
    }

    @Test
    fun `이름과 알림만 바꾸거나 같은 주기를 보내면 미뤄 둔 예정일을 지킨다`() {
        givenRoutine()
        givenPattern(cycleDays = 7, lastCompletedAt = at("2026-12-20T09:00"), nextDueAt = at("2026-12-30T09:00"))

        val res =
            service.updateRoutine(
                MEMBER_ID,
                ROUTINE_ID,
                UpdateRoutineReqDto(name = "이불 빨래", cycleDays = 7, notificationEnabled = false),
            )

        assertEquals("이불 빨래", res.name)
        assertFalse(res.notificationEnabled)
        assertEquals(7, res.cycleDays)
        assertEquals(at("2026-12-30T09:00"), res.nextDueAt)
    }

    @Test
    fun `반복 방식을 서로 바꾸면 다음 예정일을 다시 계산한다`() {
        givenRoutine()
        givenPattern(cycleDays = 7, lastCompletedAt = at("2026-12-20T09:00"), nextDueAt = at("2026-12-27T09:00"))

        val weekly = service.updateRoutine(MEMBER_ID, ROUTINE_ID, UpdateRoutineReqDto(weekdays = TUESDAY_AND_FRIDAY))
        assertNull(weekly.cycleDays)
        assertEquals(at("2026-12-25T18:00"), weekly.nextDueAt)

        val daily = service.updateRoutine(MEMBER_ID, ROUTINE_ID, UpdateRoutineReqDto(cycleDays = 10))
        assertEquals(emptyList(), daily.weekdays)
        assertEquals(10, daily.cycleDays)
        assertEquals(at("2026-12-30T09:00"), daily.nextDueAt)
    }

    @Test
    fun `오늘 이미 한 루틴을 오늘 요일로 바꾸면 다음 주부터 시작한다`() {
        givenRoutine()
        givenPattern(cycleDays = 7)
        givenCompletions("2026-12-23T08:00")

        val res = service.updateRoutine(MEMBER_ID, ROUTINE_ID, UpdateRoutineReqDto(weekdays = setOf(DayOfWeek.WEDNESDAY)))

        assertEquals(at("2026-12-30T18:00"), res.nextDueAt)
    }

    @Test
    fun `이미 밀린 루틴을 미루면 지금부터 세고 아직 남은 루틴은 예정일부터 센다`() {
        givenRoutine()
        givenPattern(cycleDays = 7, nextDueAt = at("2026-12-18T09:00"))
        assertEquals(at("2026-12-24T10:00"), service.postponeRoutine(MEMBER_ID, ROUTINE_ID, 1).nextDueAt)

        givenPattern(cycleDays = 7, nextDueAt = at("2026-12-25T09:00"))
        assertEquals(at("2026-12-26T09:00"), service.postponeRoutine(MEMBER_ID, ROUTINE_ID, 1).nextDueAt)
    }

    @Test
    fun `제안을 수락하면 주기와 예정일이 바뀌고 다시 수락해도 그대로다`() {
        givenRoutine()
        givenFiveDayHabit()

        val before = service.getRoutine(MEMBER_ID, ROUTINE_ID)
        assertEquals(7, before.cycleDays)
        assertEquals(5, before.recordedCycleDays)
        assertEquals(5, before.cycleSuggestion?.suggestedCycleDays)

        val accepted = service.acceptCycleSuggestion(MEMBER_ID, ROUTINE_ID, 5)
        assertEquals(5, accepted.cycleDays)
        assertEquals(at("2026-12-27T09:00"), accepted.nextDueAt)
        assertNull(accepted.cycleSuggestion)

        assertEquals(accepted, service.acceptCycleSuggestion(MEMBER_ID, ROUTINE_ID, 5))
    }

    @Test
    fun `지금 제안과 다른 주기는 수락할 수 없다`() {
        givenRoutine()
        givenFiveDayHabit()

        assertStatus(HttpStatus.CONFLICT) { service.acceptCycleSuggestion(MEMBER_ID, ROUTINE_ID, 4) }
        assertEquals(7, service.getRoutine(MEMBER_ID, ROUTINE_ID).cycleDays)
    }

    @Test
    fun `제안을 거절하면 주기와 예정일은 그대로고 제안이 사라진다`() {
        givenRoutine()
        givenFiveDayHabit()

        val rejected = service.rejectCycleSuggestion(MEMBER_ID, ROUTINE_ID)

        assertEquals(7, rejected.cycleDays)
        assertEquals(at("2026-12-29T09:00"), rejected.nextDueAt)
        assertEquals(5, rejected.recordedCycleDays)
        assertNull(rejected.cycleSuggestion)
        assertStatus(HttpStatus.CONFLICT) { service.acceptCycleSuggestion(MEMBER_ID, ROUTINE_ID, 5) }
    }

    @Test
    fun `분리수거는 주기를 바꾸자고 제안하지 않는다`() {
        givenRoutine(category = RoutineCategory.RECYCLING)
        givenFiveDayHabit()

        assertNull(service.getRoutine(MEMBER_ID, ROUTINE_ID).cycleSuggestion)
        assertStatus(HttpStatus.CONFLICT) { service.acceptCycleSuggestion(MEMBER_ID, ROUTINE_ID, 5) }
    }

    @Test
    fun `다른 회원의 루틴은 고치거나 제안에 답할 수 없다`() {
        givenRoutine()
        givenFiveDayHabit()

        assertStatus(HttpStatus.FORBIDDEN) { service.updateRoutine(OTHER_MEMBER_ID, ROUTINE_ID, UpdateRoutineReqDto(name = "청소")) }
        assertStatus(HttpStatus.FORBIDDEN) { service.acceptCycleSuggestion(OTHER_MEMBER_ID, ROUTINE_ID, 5) }
        assertStatus(HttpStatus.FORBIDDEN) { service.rejectCycleSuggestion(OTHER_MEMBER_ID, ROUTINE_ID) }
    }

    @Test
    fun `완료를 되돌리면 그 완료 기록만 지우고 예정일이 돌아온다`() {
        givenRoutine()
        givenPattern(cycleDays = 7, lastCompletedAt = at("2026-12-16T09:00"), nextDueAt = at("2026-12-23T09:00"))
        val before = service.getRoutine(MEMBER_ID, ROUTINE_ID)
        service.completeRoutine(MEMBER_ID, ROUTINE_ID, at("2026-12-23T10:00"))

        val restored = service.restoreSchedule(MEMBER_ID, ROUTINE_ID, before, at("2026-12-23T10:00"))

        assertEquals(before, restored)
        then(completionRepository)
            .should()
            .deleteAllByMemberIdAndActivityKeyAndCompletedAt(MEMBER_ID, activityKeyFor(ROUTINE_ID), at("2026-12-23T10:00"))
        then(postponementRepository).should(never()).deleteAllByMemberIdAndActivityKeyAndPostponedAtGreaterThanEqual(
            MEMBER_ID,
            activityKeyFor(ROUTINE_ID),
            at("2026-12-23T10:00"),
        )
    }

    @Test
    fun `미루기를 되돌리면 완료 기록은 두고 미룬 기록만 지운다`() {
        givenRoutine()
        givenPattern(cycleDays = 7, lastCompletedAt = at("2026-12-16T09:00"), nextDueAt = at("2026-12-23T09:00"))
        val before = service.getRoutine(MEMBER_ID, ROUTINE_ID)
        service.postponeRoutine(MEMBER_ID, ROUTINE_ID, 2)

        assertEquals(before, service.restoreSchedule(MEMBER_ID, ROUTINE_ID, before, at("2026-12-23T10:00")))
        then(postponementRepository)
            .should()
            .deleteAllByMemberIdAndActivityKeyAndPostponedAtGreaterThanEqual(MEMBER_ID, activityKeyFor(ROUTINE_ID), at("2026-12-23T10:00"))
        then(completionRepository)
            .should(never())
            .deleteAllByMemberIdAndActivityKeyAndCompletedAt(MEMBER_ID, activityKeyFor(ROUTINE_ID), at("2026-12-16T09:00"))
    }

    @Test
    fun `지운 루틴을 다시 만들면 반복과 예정일이 같고 완료 기록을 새 루틴으로 옮긴다`() {
        val deleted =
            RoutineResDto(
                id = 9L,
                name = "분리수거",
                category = RoutineCategory.RECYCLING,
                cycleDays = null,
                source = CycleSource.OBSERVED,
                lastCompletedAt = at("2026-12-22T19:00"),
                nextDueAt = at("2026-12-25T18:00"),
                createdAt = CREATED_AT,
                weekdays = listOf(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY),
                notificationEnabled = false,
            )

        assertEquals(deleted.copy(id = ROUTINE_ID), service.restoreRoutine(MEMBER_ID, deleted))
        then(completionRepository).should().moveTo(MEMBER_ID, activityKeyFor(9L), activityKeyFor(ROUTINE_ID))
    }

    @Test
    fun `다른 회원의 루틴은 되돌릴 수 없다`() {
        givenRoutine()
        givenPattern(cycleDays = 7)

        assertStatus(HttpStatus.FORBIDDEN) {
            service.restoreSchedule(OTHER_MEMBER_ID, ROUTINE_ID, service.getRoutine(MEMBER_ID, ROUTINE_ID), at("2026-12-23T10:00"))
        }
    }

    @Test
    fun `한 번만 할 일은 정한 날 저녁이 예정일이고 주기가 없다`() {
        val created = service.createRoutine(MEMBER_ID, createReq(dueOn = TOMORROW))

        assertTrue(created.oneTime)
        assertNull(created.cycleDays)
        assertEquals(emptyList(), created.weekdays)
        assertNull(created.lastCompletedAt)
        assertEquals(CycleSource.OBSERVED, created.source)
        assertEquals(at("2026-12-24T18:00"), created.nextDueAt)
    }

    @Test
    fun `한 번만 할 일을 완료하면 목록에서 빠지고 기록은 하나만 남으며 되돌리면 다시 나타난다`() {
        givenOneTime()
        val before = service.listRoutines(MEMBER_ID).single()

        val completed = service.completeRoutine(MEMBER_ID, ROUTINE_ID, at("2026-12-23T10:00"))
        service.completeRoutine(MEMBER_ID, ROUTINE_ID, at("2026-12-23T10:01"))

        assertNull(completed.nextDueAt)
        assertEquals(emptyList(), service.listRoutines(MEMBER_ID))
        assertEquals(completed, service.findRoutine(MEMBER_ID, ROUTINE_ID))
        assertEquals(listOf(at("2026-12-23T10:00")), completions.map { it.completedAt })

        assertEquals(before, service.restoreSchedule(MEMBER_ID, ROUTINE_ID, before, at("2026-12-23T10:00")))
        assertEquals(listOf(before), service.listRoutines(MEMBER_ID))
        then(completionRepository)
            .should()
            .deleteAllByMemberIdAndActivityKeyAndCompletedAt(MEMBER_ID, activityKeyFor(ROUTINE_ID), at("2026-12-23T10:00"))
    }

    @Test
    fun `한 번만 할 일도 미루고 되돌릴 수 있다`() {
        givenOneTime()
        val before = service.getRoutine(MEMBER_ID, ROUTINE_ID)

        val postponed = service.postponeRoutine(MEMBER_ID, ROUTINE_ID, 2)

        assertTrue(postponed.oneTime)
        assertEquals(at("2026-12-26T18:00"), postponed.nextDueAt)
        assertEquals(before, service.restoreSchedule(MEMBER_ID, ROUTINE_ID, before, at("2026-12-23T10:00")))
    }

    @Test
    fun `지운 한 번만 할 일을 다시 만들면 한 번만 할 일이다`() {
        givenOneTime()
        val deleted = service.getRoutine(MEMBER_ID, ROUTINE_ID).copy(id = 9L)
        patterns.clear()

        assertEquals(deleted.copy(id = ROUTINE_ID), service.restoreRoutine(MEMBER_ID, deleted))
    }

    @Test
    fun `한 번만 할 일의 이름을 배포된 앱이 고치면 반복이 되지만 예정일을 지키고 완료로 보이지 않는다`() {
        givenOneTime()

        // 배포된 앱의 수정 화면은 주기가 없는 할 일을 7일로 보여 주고 이름만 고쳐도 함께 보낸다.
        val res = service.updateRoutine(MEMBER_ID, ROUTINE_ID, UpdateRoutineReqDto(name = "세탁소", cycleDays = 7))

        assertFalse(res.oneTime)
        assertEquals(7, res.cycleDays)
        assertEquals(at("2026-12-24T18:00"), res.nextDueAt)
        assertNull(res.lastCompletedAt)
    }

    @Test
    fun `이름과 알림만 고치면 한 번만 할 일로 남는다`() {
        givenOneTime()

        val res = service.updateRoutine(MEMBER_ID, ROUTINE_ID, UpdateRoutineReqDto(name = "세탁소", notificationEnabled = false))

        assertTrue(res.oneTime)
        assertEquals(at("2026-12-24T18:00"), res.nextDueAt)
    }

    @Test
    fun `한 번만 할 일에는 주기를 제안하지 않는다`() {
        givenOneTime()
        givenCompletions("2026-12-07T09:00", "2026-12-12T09:00", "2026-12-17T09:00", "2026-12-22T09:00")

        assertNull(service.getRoutine(MEMBER_ID, ROUTINE_ID).cycleSuggestion)
        assertStatus(HttpStatus.CONFLICT) { service.acceptCycleSuggestion(MEMBER_ID, ROUTINE_ID, 5) }
    }

    @Test
    fun `다른 회원의 한 번만 할 일은 찾거나 완료하거나 되돌릴 수 없다`() {
        givenOneTime()
        val before = service.getRoutine(MEMBER_ID, ROUTINE_ID)

        assertNull(service.findRoutine(OTHER_MEMBER_ID, ROUTINE_ID))
        assertEquals(emptyList(), service.listRoutines(OTHER_MEMBER_ID))
        assertStatus(HttpStatus.FORBIDDEN) { service.completeRoutine(OTHER_MEMBER_ID, ROUTINE_ID, at("2026-12-23T10:00")) }
        assertStatus(HttpStatus.FORBIDDEN) { service.restoreSchedule(OTHER_MEMBER_ID, ROUTINE_ID, before, at("2026-12-23T10:00")) }
        assertEquals(before, service.getRoutine(MEMBER_ID, ROUTINE_ID))
    }

    private fun givenOneTime() {
        val routine = RoutineTask(MEMBER_ID, "세탁소 들르기", RoutineCategory.OTHER, CREATED_AT, ROUTINE_ID)
        given(routineRepository.findById(ROUTINE_ID)).willReturn(Optional.of(routine))
        given(routineRepository.findByIdAndMemberId(ROUTINE_ID, MEMBER_ID)).willReturn(routine)
        given(routineRepository.findAllByMemberId(MEMBER_ID)).willReturn(listOf(routine))
        service.createRoutine(MEMBER_ID, createReq(dueOn = TOMORROW))
    }

    private fun serviceAt(now: String) =
        RoutineServiceImpl(
            routineRepository,
            PatternServiceImpl(
                patternRepository,
                completionRepository,
                postponementRepository,
                mock(PatternAnalysisSettingRepository::class.java),
                Clock.fixed(at(now), zone),
            ),
        )

    @Test
    fun `이름과 반복을 되돌리면 요일, 마지막 완료, 미뤄 둔 예정일까지 돌아온다`() {
        givenRoutine()
        givenPattern(weekdays = TUESDAY_AND_FRIDAY, lastCompletedAt = at("2026-12-22T09:00"), nextDueAt = at("2026-12-27T18:00"))
        val before = service.getRoutine(MEMBER_ID, ROUTINE_ID)
        val changed = service.updateRoutine(MEMBER_ID, ROUTINE_ID, UpdateRoutineReqDto(name = "이불 빨래", cycleDays = 3))
        assertEquals(at("2026-12-25T09:00"), changed.nextDueAt)

        assertEquals(before, service.restoreRepeat(MEMBER_ID, before))

        assertEquals(before, service.getRoutine(MEMBER_ID, ROUTINE_ID))
        assertStatus(HttpStatus.FORBIDDEN) { service.restoreRepeat(OTHER_MEMBER_ID, before) }
    }

    @Test
    fun `아직 하지 않은 한 번만 할 일을 반복으로 바꾼 것을 되돌리면 다시 한 번만 한다`() {
        givenRoutine()
        givenPattern(nextDueAt = at("2026-12-25T18:00"))
        val before = service.getRoutine(MEMBER_ID, ROUTINE_ID)
        assertFalse(service.updateRoutine(MEMBER_ID, ROUTINE_ID, UpdateRoutineReqDto(cycleDays = 7)).oneTime)

        val restored = service.restoreRepeat(MEMBER_ID, before)

        assertTrue(restored.oneTime)
        assertEquals(at("2026-12-25T18:00"), restored.nextDueAt)
    }

    @Test
    fun `완료한 루틴은 실제 완료만 찾고 주기를 정한 시각이나 마지막으로 한 날은 뺀다`() {
        val from = at("2026-12-23T00:00")
        val to = at("2026-12-24T00:00")
        given(routineRepository.findAllByMemberId(MEMBER_ID)).willReturn(
            listOf(
                RoutineTask(MEMBER_ID, "빨래", RoutineCategory.LAUNDRY, CREATED_AT, 1L),
                RoutineTask(MEMBER_ID, "청소", RoutineCategory.CLEANING, at("2026-12-23T09:00"), 2L),
                RoutineTask(MEMBER_ID, "환기", RoutineCategory.OTHER, CREATED_AT, 3L),
            ),
        )
        given(completionRepository.findAllByMemberIdAndCompletedAtGreaterThanEqualAndCompletedAtLessThanEqual(MEMBER_ID, from, to))
            .willReturn(
                listOf(
                    ActivityCompletion(MEMBER_ID, activityKeyFor(1L), at("2026-12-23T08:00")),
                    ActivityCompletion(MEMBER_ID, activityKeyFor(1L), at("2026-12-23T09:00")),
                    ActivityCompletion(MEMBER_ID, activityKeyFor(2L), at("2026-12-23T09:00").plusSeconds(3)),
                ),
            )

        assertEquals(setOf(1L), service.findCompletedRoutineIds(MEMBER_ID, from, to))
        assertEquals(emptySet(), service.findCompletedRoutineIds(OTHER_MEMBER_ID, from, to))
    }

    private fun at(dateTime: String): Instant = LocalDateTime.parse(dateTime).atZone(zone).toInstant()

    private fun createReq(
        initialCycleDays: Int? = null,
        weekdays: Set<DayOfWeek>? = null,
        dueOn: LocalDate? = null,
    ) = CreateRoutineReqDto("분리수거", RoutineCategory.RECYCLING, initialCycleDays, weekdays, dueOn)

    private fun givenRoutine(category: RoutineCategory = RoutineCategory.LAUNDRY) {
        given(
            routineRepository.findById(ROUTINE_ID),
        ).willReturn(Optional.of(RoutineTask(MEMBER_ID, "빨래", category, CREATED_AT, ROUTINE_ID)))
    }

    private fun givenPattern(
        cycleDays: Int? = null,
        weekdays: Set<DayOfWeek>? = null,
        lastCompletedAt: Instant? = null,
        nextDueAt: Instant? = null,
    ) {
        patterns.clear()
        patterns +=
            ActivityPattern(
                memberId = MEMBER_ID,
                activityKey = activityKeyFor(ROUTINE_ID),
                cycleDays = cycleDays,
                source = CycleSource.OBSERVED,
                lastCompletedAt = lastCompletedAt,
                nextDueAt = nextDueAt,
                weekdays = weekdays,
            )
    }

    private fun givenCompletions(vararg completedAt: String) {
        completions += completedAt.map { ActivityCompletion(MEMBER_ID, activityKeyFor(ROUTINE_ID), at(it)) }
    }

    /** 7일로 정했지만 5일마다 완료한 루틴. 마지막 완료는 어제다. */
    private fun givenFiveDayHabit() {
        givenPattern(cycleDays = 7, lastCompletedAt = at("2026-12-22T09:00"), nextDueAt = at("2026-12-29T09:00"))
        givenCompletions("2026-12-07T09:00", "2026-12-12T09:00", "2026-12-17T09:00", "2026-12-22T09:00")
    }

    private fun assertStatus(
        status: HttpStatus,
        block: () -> Unit,
    ) = assertEquals(status, assertFailsWith<ExpectedException> { block() }.status)

    private companion object {
        const val MEMBER_ID = 1L
        const val OTHER_MEMBER_ID = 2L
        const val ROUTINE_ID = 3L
        val CREATED_AT: Instant = Instant.parse("2026-01-01T00:00:00Z")
        val TOMORROW: LocalDate = LocalDate.of(2026, 12, 24)
        val TUESDAY_AND_FRIDAY = setOf(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY)
    }
}
