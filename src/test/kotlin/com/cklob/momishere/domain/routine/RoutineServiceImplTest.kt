package com.cklob.momishere.domain.routine

import com.cklob.momishere.domain.pattern.ActivityCompletionRepository
import com.cklob.momishere.domain.pattern.ActivityPattern
import com.cklob.momishere.domain.pattern.ActivityPatternRepository
import com.cklob.momishere.domain.pattern.ActivityPostponementRepository
import com.cklob.momishere.domain.pattern.CycleSource
import com.cklob.momishere.domain.pattern.PatternAnalysisSettingRepository
import com.cklob.momishere.domain.pattern.PatternServiceImpl
import org.mockito.BDDMockito.given
import org.mockito.Mockito.anyCollection
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.verifyNoInteractions
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class RoutineServiceImplTest {
    private val routineRepository = mock(RoutineTaskRepository::class.java)
    private val patternRepository = mock(ActivityPatternRepository::class.java)
    private val service =
        RoutineServiceImpl(
            routineRepository,
            PatternServiceImpl(
                patternRepository,
                mock(ActivityCompletionRepository::class.java),
                mock(ActivityPostponementRepository::class.java),
                mock(PatternAnalysisSettingRepository::class.java),
            ),
        )

    @Test
    fun `루틴 수가 늘어도 패턴은 한 번만 조회한다`() {
        givenRoutines(*(1L..20L).toList().toLongArray())
        givenPatterns()

        assertEquals(20, service.listRoutines(MEMBER_ID).size)

        assertEquals(1, mockingDetails(patternRepository).invocations.size)
        assertEquals(1, mockingDetails(routineRepository).invocations.size)
    }

    @Test
    fun `루틴 순서를 지키고 패턴이 없는 루틴은 기본값으로 응답한다`() {
        givenRoutines(3L, 1L, 2L)
        givenPatterns(pattern(MEMBER_ID, "ROUTINE:1", 7), pattern(MEMBER_ID, "ROUTINE:3", 14))

        assertEquals(
            listOf(
                routineRes(3L, 14, CycleSource.OBSERVED, COMPLETED_AT, DUE_AT),
                routineRes(1L, 7, CycleSource.OBSERVED, COMPLETED_AT, DUE_AT),
                routineRes(2L, null, CycleSource.ESTIMATED, null, null),
            ),
            service.listRoutines(MEMBER_ID),
        )
    }

    @Test
    fun `같은 키를 쓰는 다른 회원의 패턴은 섞이지 않는다`() {
        givenRoutines(1L, 2L)
        givenPatterns(
            pattern(MEMBER_ID, "ROUTINE:1", 7),
            pattern(OTHER_MEMBER_ID, "ROUTINE:1", 99),
            pattern(OTHER_MEMBER_ID, "ROUTINE:2", 99),
        )

        assertEquals(listOf(7, null), service.listRoutines(MEMBER_ID).map { it.cycleDays })
    }

    @Test
    fun `루틴이 없으면 패턴을 조회하지 않는다`() {
        givenRoutines()

        assertEquals(emptyList(), service.listRoutines(MEMBER_ID))

        verifyNoInteractions(patternRepository)
    }

    private fun givenRoutines(vararg ids: Long) {
        given(routineRepository.findAllByMemberId(MEMBER_ID)).willReturn(
            ids.map { RoutineTask(MEMBER_ID, "루틴$it", RoutineCategory.entries.first(), CREATED_AT, it) },
        )
    }

    /** DB처럼 회원과 키로 걸러 돌려준다. */
    private fun givenPatterns(vararg patterns: ActivityPattern) {
        given(patternRepository.findByMemberIdAndActivityKey(anyLong(), anyString())).willAnswer { call ->
            patterns.find { it.memberId == call.getArgument<Long>(0) && it.activityKey == call.getArgument<String>(1) }
        }
        given(patternRepository.findAllByMemberIdAndActivityKeyIn(anyLong(), anyCollection())).willAnswer { call ->
            patterns.filter {
                it.memberId == call.getArgument<Long>(0) && it.activityKey in call.getArgument<Collection<String>>(1)
            }
        }
    }

    private fun pattern(
        memberId: Long,
        activityKey: String,
        cycleDays: Int,
    ) = ActivityPattern(memberId, activityKey, cycleDays, CycleSource.OBSERVED, COMPLETED_AT, DUE_AT)

    private fun routineRes(
        id: Long,
        cycleDays: Int?,
        source: CycleSource,
        lastCompletedAt: Instant?,
        nextDueAt: Instant?,
    ) = RoutineResDto(id, "루틴$id", RoutineCategory.entries.first(), cycleDays, source, lastCompletedAt, nextDueAt, CREATED_AT)

    private companion object {
        const val MEMBER_ID = 1L
        const val OTHER_MEMBER_ID = 2L
        val CREATED_AT: Instant = Instant.parse("2026-01-01T00:00:00Z")
        val COMPLETED_AT: Instant = Instant.parse("2026-01-02T00:00:00Z")
        val DUE_AT: Instant = Instant.parse("2026-01-09T00:00:00Z")
    }
}
