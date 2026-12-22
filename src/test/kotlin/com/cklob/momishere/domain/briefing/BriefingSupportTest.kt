package com.cklob.momishere.domain.briefing

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.calendar.WeatherForecast
import com.cklob.momishere.domain.calendar.localizeWeatherSummary
import com.cklob.momishere.global.ai.client.models.BriefingRequest
import com.cklob.momishere.global.ai.client.models.Weather
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import com.cklob.momishere.global.ai.client.models.BriefingItem as AiBriefingItem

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

    @Test
    fun `꼼꼼형은 AI 서비스의 thorough 스타일이다`() {
        assertEquals(BriefingRequest.Style.THOROUGH, AiStyle.METICULOUS.toBriefingStyle())
    }

    @Test
    fun `날씨 요약에서 대표 날씨를 고른다`() {
        val rain = WeatherForecast(regionCode = "11", summary = "비", temperatureCelsius = 12.5).toAiWeather()

        assertEquals(Weather.Condition.RAIN, rain?.condition)
        assertEquals(12.5, rain?.tempMax?.toDouble())
    }

    @Test
    fun `알 수 없는 날씨 요약은 보내지 않는다`() {
        assertNull(WeatherForecast(regionCode = "11", summary = "황사", temperatureCelsius = 3.0).toAiWeather())
    }

    @Test
    fun `AI 우선순위 숫자를 표시 우선순위로 바꾼다`() {
        fun item(priority: AiBriefingItem.Priority) =
            AiBriefingItem("id", AiBriefingItem.Kind.CHORE, "t", "r", priority, AiBriefingItem.Source.AI)

        assertEquals(BriefingPriority.HIGH, item(AiBriefingItem.Priority._1).toBriefingPriority())
        assertEquals(BriefingPriority.LOW, item(AiBriefingItem.Priority._3).toBriefingPriority())
    }

    @Test
    fun `브리핑 날씨 제목과 요약과 AI 날씨 변환은 영어와 일본어를 지원한다`() {
        assertEquals("Today's Weather", todayWeatherTitle(MemberLanguage.EN))
        assertEquals("今日の天気", todayWeatherTitle(MemberLanguage.JA))

        val enSummary = localizeWeatherSummary("맑음", MemberLanguage.EN)
        val jaSummary = localizeWeatherSummary("비", MemberLanguage.JA)
        assertEquals("Clear", enSummary)
        assertEquals("雨", jaSummary)

        val enForecast = WeatherForecast(regionCode = "11", summary = enSummary, temperatureCelsius = 20.0)
        val jaForecast = WeatherForecast(regionCode = "11", summary = jaSummary, temperatureCelsius = 14.0)
        assertEquals("Today's weather: Clear, 20.0°C", weatherReason(enForecast, MemberLanguage.EN))
        assertEquals("今日の天気: 雨、14.0°C", weatherReason(jaForecast, MemberLanguage.JA))
        assertEquals(Weather.Condition.CLEAR, enForecast.toAiWeather()?.condition)
        assertEquals(Weather.Condition.RAIN, jaForecast.toAiWeather()?.condition)
    }
}
