package com.cklob.momishere.domain.pattern

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PatternEstimationTest {
    @Test
    fun `완료 기록이 하나뿐이면 추정할 수 없다`() {
        assertNull(estimateCycleDays(listOf(Instant.parse("2026-01-01T00:00:00Z"))))
    }

    @Test
    fun `완료 기록이 없으면 추정할 수 없다`() {
        assertNull(estimateCycleDays(emptyList()))
    }

    @Test
    fun `간격이 일정하면 그 간격이 추정 주기다`() {
        val completions =
            listOf(
                Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-08T00:00:00Z"),
                Instant.parse("2026-01-15T00:00:00Z"),
            )

        assertEquals(7, estimateCycleDays(completions))
    }

    @Test
    fun `입력 순서와 무관하게 시간순으로 간격을 계산한다`() {
        val completions =
            listOf(
                Instant.parse("2026-01-15T00:00:00Z"),
                Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-08T00:00:00Z"),
            )

        assertEquals(7, estimateCycleDays(completions))
    }

    @Test
    fun `평균 간격은 가장 가까운 정수로 반올림한다`() {
        val completions =
            listOf(
                Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-04T00:00:00Z"),
                Instant.parse("2026-01-09T00:00:00Z"),
            )

        assertEquals(4, estimateCycleDays(completions))
    }

    @Test
    fun `같은 날 중복 완료로 간격이 0이 나와도 최소 1일로 본다`() {
        val completions =
            listOf(
                Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-01T12:00:00Z"),
            )

        assertEquals(1, estimateCycleDays(completions))
    }

    @Test
    fun `다음 예정일은 마지막 완료일에서 주기만큼 더한 날이다`() {
        val lastCompletedAt = Instant.parse("2026-01-01T00:00:00Z")

        assertEquals(Instant.parse("2026-01-08T00:00:00Z"), nextDueAt(lastCompletedAt, cycleDays = 7))
    }
}
