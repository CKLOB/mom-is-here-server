package com.cklob.momishere.domain.briefing

import com.cklob.momishere.domain.calendar.WeatherForecast
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class BriefingSupportTest {
    private val now = Instant.parse("2026-01-10T09:00:00Z")

    @Test
    fun `예정일이 지났으면 HIGH다`() {
        assertEquals(BriefingPriority.HIGH, routinePriority(nextDueAt = now.minusSeconds(1), now = now))
    }

    @Test
    fun `예정일이 아직 안 지났으면 MEDIUM이다`() {
        assertEquals(BriefingPriority.MEDIUM, routinePriority(nextDueAt = now.plusSeconds(1), now = now))
    }

    @Test
    fun `예정일이 지난 작업의 근거는 놓쳤다는 문구다`() {
        assertEquals("빨래 할 때를 놓쳤어요.", routineReason("빨래", now.minusSeconds(1), now))
    }

    @Test
    fun `예정일이 오늘인 작업의 근거는 오늘이라는 문구다`() {
        assertEquals("빨래 할 때가 오늘이에요.", routineReason("빨래", now.plusSeconds(1), now))
    }

    @Test
    fun `일정 근거는 일정 제목을 포함한다`() {
        assertEquals("오늘 일정이 있어요: 병원 예약", calendarReason("병원 예약"))
    }

    @Test
    fun `날씨 근거는 요약과 온도를 포함한다`() {
        val forecast = WeatherForecast(regionCode = "11", summary = "비", temperatureCelsius = 12.5)

        assertEquals("오늘 날씨: 비, 12.5°C", weatherReason(forecast))
    }
}
