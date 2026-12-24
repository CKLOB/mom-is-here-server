package com.cklob.momishere.domain.routine

import com.cklob.momishere.domain.pattern.ActivityCompletionRepository
import com.cklob.momishere.domain.pattern.ActivityPattern
import com.cklob.momishere.domain.pattern.ActivityPatternRepository
import com.cklob.momishere.domain.pattern.ActivityPostponementRepository
import com.cklob.momishere.domain.pattern.PatternAnalysisSettingRepository
import com.cklob.momishere.domain.pattern.PatternServiceImpl
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.BDDMockito.given
import org.mockito.Mockito.any
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.anyString
import org.mockito.Mockito.mock
import org.springframework.http.HttpStatus
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Optional
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** 반복에 정한 시각과 장소. 지금은 2026-12-23(수) 10:00이다. */
class RoutineRepeatTimeTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val routineRepository = mock(RoutineTaskRepository::class.java)
    private val patternRepository = mock(ActivityPatternRepository::class.java)
    private val completionRepository = mock(ActivityCompletionRepository::class.java)
    private val service = serviceAt("2026-12-23T10:00")

    private val routines = mutableListOf<RoutineTask>()
    private val patterns = mutableListOf<ActivityPattern>()

    @BeforeTest
    fun setUp() {
        given(routineRepository.save(any(RoutineTask::class.java))).willAnswer { call ->
            val it = call.getArgument<RoutineTask>(0)
            RoutineTask(it.memberId, it.name, it.category, it.createdAt, routines.size + 1L, it.location).also(routines::add)
        }
        given(routineRepository.findById(anyLong())).willAnswer { call ->
            Optional.ofNullable(routines.find { it.id == call.getArgument<Long>(0) })
        }
        given(patternRepository.save(any(ActivityPattern::class.java))).willAnswer { call ->
            call.getArgument<ActivityPattern>(0).also { if (it !in patterns) patterns += it }
        }
        given(patternRepository.findByMemberIdAndActivityKey(anyLong(), anyString())).willAnswer { call ->
            patterns.find { it.memberId == call.getArgument<Long>(0) && it.activityKey == call.getArgument<String>(1) }
        }
    }

    @Test
    fun `며칠마다 하는 일은 만들 때도 늦게 완료해도 정한 시각이 예정 시각이다`() {
        val created = createCycle(3, EVENING)
        assertEquals(at("2026-12-26T20:00"), created.nextDueAt)
        assertEquals(EVENING to "1층 수거장", created.repeatTime to created.location)

        assertEquals(at("2026-12-31T20:00"), complete(created, "2026-12-28T23:40").nextDueAt)
        assertEquals(at("2027-01-01T20:00"), complete(created, "2026-12-29T07:10").nextDueAt)
    }

    @Test
    fun `요일마다 하는 일은 오늘 그 시각이 남았으면 오늘이고 지났으면 다음 요일이다`() {
        val wednesday = CreateRoutineReqDto("분리수거", RoutineCategory.RECYCLING, weekdays = setOf(DayOfWeek.WEDNESDAY))
        val evening = RepeatDetail(EVENING, null)

        val today = serviceAt("2026-12-23T19:00").createRoutine(MEMBER_ID, wednesday, evening)
        assertEquals(at("2026-12-23T20:00"), today.nextDueAt)
        assertEquals(at("2026-12-30T20:00"), serviceAt("2026-12-23T20:00").createRoutine(MEMBER_ID, wednesday, evening).nextDueAt)
        assertEquals(at("2026-12-30T20:00"), complete(today, "2026-12-23T23:00").nextDueAt)
    }

    @Test
    fun `미루기는 날짜만 옮기고 밀린 일은 오늘부터 센다`() {
        val created = createCycle(3, EVENING)
        assertEquals(at("2026-12-27T20:00"), service.postponeRoutine(MEMBER_ID, created.id, 1).nextDueAt)

        val late = serviceAt("2026-12-29T21:30").postponeRoutine(MEMBER_ID, created.id, 1)
        assertEquals(at("2026-12-30T20:00"), late.nextDueAt)
    }

    @Test
    fun `시각만 바꾸면 미뤄 둔 날짜를 지키고 시각을 지우면 시각이 없던 때의 예정 시각으로 돌아간다`() {
        val created = createCycle(3, EVENING)
        service.postponeRoutine(MEMBER_ID, created.id, 1)

        val morning =
            service.updateRoutine(
                MEMBER_ID,
                created.id,
                UpdateRoutineReqDto(cycleDays = 3),
                RepeatDetail(LocalTime.of(8, 30), null),
            )
        assertEquals(at("2026-12-27T08:30"), morning.nextDueAt)
        assertNull(morning.location)

        val cleared = service.updateRoutine(MEMBER_ID, created.id, UpdateRoutineReqDto(), RepeatDetail(null, null))
        assertEquals(at("2026-12-27T10:00"), cleared.nextDueAt)
        assertNull(cleared.repeatTime)

        val weekly = UpdateRoutineReqDto(weekdays = setOf(DayOfWeek.FRIDAY))
        assertEquals(at("2026-12-25T20:00"), service.updateRoutine(MEMBER_ID, created.id, weekly, RepeatDetail(EVENING, null)).nextDueAt)
        assertEquals(at("2026-12-25T18:00"), service.updateRoutine(MEMBER_ID, created.id, weekly, RepeatDetail(null, null)).nextDueAt)
    }

    @Test
    fun `예전 API로 이름과 반복을 고쳐도 시각과 장소가 남는다`() {
        val created = createCycle(3, EVENING)

        val renamed = service.updateRoutine(MEMBER_ID, created.id, UpdateRoutineReqDto(name = "재활용", cycleDays = 3))
        assertEquals(created.copy(name = "재활용"), renamed)

        val daily = service.updateRoutine(MEMBER_ID, created.id, UpdateRoutineReqDto(cycleDays = 7))
        val weekly = service.updateRoutine(MEMBER_ID, created.id, UpdateRoutineReqDto(weekdays = setOf(DayOfWeek.FRIDAY)))
        assertEquals(listOf(at("2026-12-30T20:00"), at("2026-12-25T20:00")), listOf(daily.nextDueAt, weekly.nextDueAt))
        assertEquals(setOf(EVENING to "1층 수거장"), listOf(daily, weekly).map { it.repeatTime to it.location }.toSet())
    }

    @Test
    fun `시각이 없으면 장소가 있어도 예정 시각은 마지막 완료 시각과 18시를 따른다`() {
        val cycle = createCycle(3, time = null)
        assertEquals(at("2026-12-26T10:00"), cycle.nextDueAt)
        assertEquals(at("2026-12-27T10:00"), service.postponeRoutine(MEMBER_ID, cycle.id, 1).nextDueAt)
        assertEquals(at("2026-12-29T21:30"), serviceAt("2026-12-28T21:30").postponeRoutine(MEMBER_ID, cycle.id, 1).nextDueAt)
        assertEquals(at("2026-12-31T23:40"), complete(cycle, "2026-12-28T23:40").nextDueAt)
        // 시각을 정한 적이 없는 일은 장소만 고쳐도 예정 시각이 그대로다.
        val moved = service.updateRoutine(MEMBER_ID, cycle.id, UpdateRoutineReqDto(cycleDays = 3), RepeatDetail(null, "2층"))
        assertEquals(at("2026-12-31T23:40") to "2층", moved.nextDueAt to moved.location)

        val weekly = CreateRoutineReqDto("분리수거", RoutineCategory.RECYCLING, weekdays = setOf(DayOfWeek.FRIDAY))
        val friday = service.createRoutine(MEMBER_ID, weekly, RepeatDetail(null, "1층"))
        assertEquals(at("2026-12-25T18:00"), friday.nextDueAt)
        assertEquals(at("2027-01-01T18:00"), complete(friday, "2026-12-25T23:00").nextDueAt)
    }

    @Test
    fun `지운 반복을 되살리면 시각과 장소도 돌아온다`() {
        val deleted = createCycle(3, EVENING)

        val restored = service.restoreRoutine(MEMBER_ID, deleted)

        assertEquals(deleted.copy(id = restored.id), restored)
        assertEquals(at("2026-12-31T20:00"), complete(restored, "2026-12-28T23:40").nextDueAt)
    }

    @Test
    fun `바꾼 시각을 되돌리면 전의 시각과 미뤄 둔 예정일로 돌아온다`() {
        listOf(EVENING, null).forEach { time ->
            val created = createCycle(3, time)
            val before = service.postponeRoutine(MEMBER_ID, created.id, 1)
            service.updateRoutine(MEMBER_ID, created.id, UpdateRoutineReqDto(), RepeatDetail(LocalTime.of(8, 30), created.location))

            assertEquals(before, service.restoreRepeat(MEMBER_ID, before))

            val completed = complete(before, "2026-12-28T23:40").nextDueAt
            assertEquals(if (time == null) at("2026-12-31T23:40") else at("2026-12-31T20:00"), completed)
        }
    }

    @Test
    fun `며칠마다 하던 일과 한 번만 할 일을 요일 반복으로 바꿨다가 되돌리면 반복과 시각과 미뤄 둔 예정일과 장소가 돌아온다`() {
        val once = CreateRoutineReqDto("세탁소", RoutineCategory.OTHER, dueOn = LocalDate.of(2026, 12, 24))
        val cycles = listOf(EVENING, null).map { service.postponeRoutine(MEMBER_ID, createCycle(3, it).id, 1) }
        val weekly = UpdateRoutineReqDto(name = "재활용", weekdays = setOf(DayOfWeek.WEDNESDAY, DayOfWeek.SATURDAY))

        (cycles + service.createRoutine(MEMBER_ID, once)).forEach { before ->
            val detail = RepeatDetail(LocalTime.of(8, 30), before.location)
            val changed = service.updateRoutine(MEMBER_ID, before.id, weekly, detail)
            assertEquals(at("2026-12-26T08:30") to false, changed.nextDueAt to changed.oneTime)

            assertEquals(before, service.restoreRepeat(MEMBER_ID, before))
            assertEquals(before, service.getRoutine(MEMBER_ID, before.id))
        }
    }

    @Test
    fun `다른 회원은 시각과 장소를 바꿀 수 없다`() {
        val created = createCycle(3, EVENING)

        val error =
            assertFailsWith<ExpectedException> {
                service.updateRoutine(OTHER_MEMBER_ID, created.id, UpdateRoutineReqDto(), RepeatDetail(null, null))
            }

        assertEquals(HttpStatus.FORBIDDEN, error.status)
        assertEquals(created, service.getRoutine(MEMBER_ID, created.id))
    }

    private fun createCycle(
        days: Int,
        time: LocalTime?,
    ) = service.createRoutine(
        MEMBER_ID,
        CreateRoutineReqDto("분리수거", RoutineCategory.RECYCLING, initialCycleDays = days),
        RepeatDetail(time, "1층 수거장"),
    )

    private fun complete(
        routine: RoutineResDto,
        completedAt: String,
    ) = serviceAt(completedAt).completeRoutine(MEMBER_ID, routine.id, at(completedAt))

    private fun serviceAt(now: String) =
        RoutineServiceImpl(
            routineRepository,
            PatternServiceImpl(
                patternRepository,
                completionRepository,
                mock(ActivityPostponementRepository::class.java),
                mock(PatternAnalysisSettingRepository::class.java),
                Clock.fixed(at(now), zone),
            ),
        )

    private fun at(dateTime: String): Instant = LocalDateTime.parse(dateTime).atZone(zone).toInstant()

    private companion object {
        const val MEMBER_ID = 1L
        const val OTHER_MEMBER_ID = 2L
        val EVENING: LocalTime = LocalTime.of(20, 0)
    }
}
