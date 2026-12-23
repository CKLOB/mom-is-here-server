package com.cklob.momishere.domain.pattern

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 지금은 2026-11-01부터 60일째 되는 날이다. */
class PostponementSummaryTest {
    private val zone = ZoneId.of("Asia/Seoul")

    @Test
    fun `완료할 때마다 미루면 미룬 일수의 중앙값만큼 주기를 늘리자고 한다`() {
        val summary = summarize(7, postponed = listOf(7 to 1, 8 to 1, 17 to 2, 30 to 3), completed = listOf(9, 19, 33))

        assertEquals(PostponementSummary(postponeCount = 4, completionCount = 3, frequent = true, suggestedCycleDays = 9), summary)
    }

    @Test
    fun `미룬 날이 3번보다 적거나 완료한 날보다 적으면 자주 미루는 일이 아니다`() {
        assertFalse(summarize(7, postponed = listOf(7 to 1, 14 to 1), completed = listOf(8)).frequent)
        assertFalse(summarize(1, postponed = listOf(1 to 1, 2 to 1, 3 to 1), completed = listOf(4, 5, 6, 7)).frequent)
    }

    @Test
    fun `같은 날 여러 번 미루면 한 번으로 센다`() {
        assertEquals(1, summarize(7, postponed = listOf(7 to 1, 7 to 1, 7 to 1), completed = emptyList()).postponeCount)
    }

    @Test
    fun `오래 미뤄도 지금 주기의 두 배까지만 제안한다`() {
        val postponed = listOf(1 to 30, 2 to 30, 3 to 30)

        assertEquals(14, summarize(7, postponed, completed = emptyList()).suggestedCycleDays)
        assertEquals(2, summarize(1, postponed, completed = emptyList()).suggestedCycleDays)
    }

    @Test
    fun `제안에 답하기 전과 90일보다 오래된 기록은 세지 않는다`() {
        val postponed = listOf(-31 to 1, 7 to 1, 14 to 1, 21 to 1)

        assertEquals(3, summarize(7, postponed, completed = emptyList()).postponeCount)
        assertEquals(1, summarize(7, postponed, completed = emptyList(), decidedAt = at(15)).postponeCount)
    }

    @Test
    fun `완료 기록을 다 읽지 못했으면 읽은 기간 안에서만 견준다`() {
        val completed = (40..51).toList()

        val summary = summarize(1, postponed = listOf(1 to 1, 2 to 1, 3 to 1, 41 to 1), completed = completed)

        assertEquals(1, summary.postponeCount)
        assertEquals(12, summary.completionCount)
    }

    @Test
    fun `완료 기록으로 만든 주기 제안이 있거나 요일 반복이면 주기를 제안하지 않는다`() {
        val postponed = listOf(7 to 2, 16 to 2, 25 to 2, 34 to 2)
        val recorded = summarize(7, postponed, completed = listOf(9, 18, 27, 36))
        assertTrue(recorded.frequent)
        assertNull(recorded.suggestedCycleDays)

        val weekly = summarize(null, postponed, completed = emptyList())
        assertTrue(weekly.frequent)
        assertNull(weekly.suggestedCycleDays)
    }

    private fun summarize(
        cycleDays: Int?,
        postponed: List<Pair<Int, Int>>,
        completed: List<Int>,
        decidedAt: Instant? = null,
    ) = summarizePostponements(
        ActivityPattern(1L, KEY, cycleDays = cycleDays, source = CycleSource.OBSERVED, cycleDecidedAt = decidedAt),
        postponed.map { (day, days) -> ActivityPostponement(1L, KEY, at(day), days) },
        completed.map { at(it) },
        now = at(60),
        zone = zone,
    )

    private fun at(offset: Int): Instant =
        LocalDate
            .of(2026, 11, 1)
            .plusDays(offset.toLong())
            .atTime(9, 0)
            .atZone(zone)
            .toInstant()

    private companion object {
        const val KEY = "ROUTINE:1"
    }
}
