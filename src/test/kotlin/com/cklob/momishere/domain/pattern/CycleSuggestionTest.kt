package com.cklob.momishere.domain.pattern

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CycleSuggestionTest {
    private val zone = ZoneId.of("Asia/Seoul")

    @Test
    fun `7일 루틴을 5일 간격으로 완료하면 5일로 바꾸자고 제안한다`() {
        assertEquals(CycleSuggestionResDto(7, 5, 3), suggest(cycleDays = 7, completions = days(0, 5, 10, 15)))
    }

    @Test
    fun `완료 간격이 3개보다 적으면 제안하지 않는다`() {
        assertNull(suggest(cycleDays = 7, completions = days(0, 5, 10)))
    }

    @Test
    fun `완료 간격이 고르지 않으면 제안하지 않는다`() {
        assertNull(suggest(cycleDays = 7, completions = days(0, 1, 11, 14, 26)))
    }

    @Test
    fun `한 번 건너뛴 간격에는 끌려가지 않는다`() {
        assertEquals(5, suggest(cycleDays = 7, completions = days(0, 5, 15, 20, 25))?.suggestedCycleDays)
    }

    @Test
    fun `지금 주기와 20퍼센트보다 적게 차이 나면 제안하지 않는다`() {
        assertNull(suggest(cycleDays = 7, completions = days(0, 6, 12, 18)))
        assertEquals(4, suggest(cycleDays = 5, completions = days(0, 4, 8, 12))?.suggestedCycleDays)
    }

    @Test
    fun `같은 날 여러 번 누른 완료는 한 번으로 본다`() {
        val completions = days(0, 5, 10) + at(5, hour = 22) + at(10, hour = 1)

        assertNull(suggest(cycleDays = 7, completions = completions))
    }

    @Test
    fun `습관이 바뀌면 오래된 간격보다 요즘 간격을 따른다`() {
        assertEquals(5, suggest(cycleDays = 7, completions = days(0, 7, 14, 21, 28, 33, 38, 43))?.suggestedCycleDays)
    }

    @Test
    fun `제안에 답한 뒤에는 새 완료가 3번 쌓여야 다시 제안한다`() {
        val decidedAt = at(15, hour = 20)

        assertNull(suggest(7, days(0, 5, 10, 15), decidedAt))
        assertNull(suggest(7, days(0, 5, 10, 15, 20, 25), decidedAt))
        assertEquals(CycleSuggestionResDto(7, 5, 3), suggest(7, days(0, 5, 10, 15, 20, 25, 30), decidedAt))
    }

    @Test
    fun `요일 반복과 회원이 정하지 않은 주기에는 제안하지 않는다`() {
        val completions = days(0, 5, 10, 15)

        assertNull(
            suggestCycle(ActivityPattern(1L, KEY, source = CycleSource.OBSERVED, weekdays = setOf(DayOfWeek.FRIDAY)), completions, zone),
        )
        assertNull(suggestCycle(ActivityPattern(1L, KEY, cycleDays = 7, source = CycleSource.ESTIMATED), completions, zone))
    }

    private fun suggest(
        cycleDays: Int,
        completions: List<Instant>,
        decidedAt: Instant? = null,
    ) = suggestCycle(
        ActivityPattern(1L, KEY, cycleDays = cycleDays, source = CycleSource.OBSERVED, cycleDecidedAt = decidedAt),
        completions,
        zone,
    )

    private fun days(vararg offsets: Int) = offsets.map { at(it) }

    private fun at(
        offset: Int,
        hour: Int = 9,
    ): Instant =
        LocalDate
            .of(2026, 11, 1)
            .plusDays(offset.toLong())
            .atTime(hour, 0)
            .atZone(zone)
            .toInstant()

    private companion object {
        const val KEY = "ROUTINE:1"
    }
}
