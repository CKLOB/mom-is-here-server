package com.cklob.momishere.domain.briefing

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.calendar.WeatherForecast
import com.cklob.momishere.global.ai.client.models.BriefingRequest
import com.cklob.momishere.global.ai.client.models.Weather
import java.time.Instant
import com.cklob.momishere.global.ai.client.models.BriefingItem as AiBriefingItem

/** 예정일이 이미 지났으면 HIGH, 아직 오늘 안이면 MEDIUM. */
fun routinePriority(
    nextDueAt: Instant,
    now: Instant,
): BriefingPriority = if (nextDueAt.isBefore(now)) BriefingPriority.HIGH else BriefingPriority.MEDIUM

fun routineReason(
    routineName: String,
    nextDueAt: Instant,
    now: Instant,
): String = if (nextDueAt.isBefore(now)) "$routineName 할 때를 놓쳤어요." else "$routineName 할 때가 오늘이에요."

fun calendarReason(eventTitle: String): String = "오늘 일정이 있어요: $eventTitle"

fun weatherReason(forecast: WeatherForecast): String = "오늘 날씨: ${forecast.summary}, ${forecast.temperatureCelsius}°C"

fun AiStyle.toBriefingStyle() =
    when (this) {
        AiStyle.GENTLE -> BriefingRequest.Style.GENTLE
        AiStyle.METICULOUS -> BriefingRequest.Style.THOROUGH
        AiStyle.CHEERFUL -> BriefingRequest.Style.CHEERFUL
        AiStyle.PRACTICAL -> BriefingRequest.Style.PRACTICAL
    }

/** 요약 문구에서 대표 날씨를 고른다. 모르는 문구는 틀린 값을 보내지 않도록 null이다. */
fun WeatherForecast.toAiWeather(): Weather? {
    val condition =
        when {
            "눈" in summary -> Weather.Condition.SNOW
            "비" in summary || "소나기" in summary -> Weather.Condition.RAIN
            "흐림" in summary || "구름" in summary -> Weather.Condition.CLOUDY
            "맑" in summary -> Weather.Condition.CLEAR
            else -> return null
        }
    val temperature = temperatureCelsius.toBigDecimal()
    return Weather(condition = condition, tempMin = temperature, tempMax = temperature)
}

fun AiBriefingItem.toBriefingPriority() =
    when (priority) {
        AiBriefingItem.Priority._1 -> BriefingPriority.HIGH
        AiBriefingItem.Priority._2 -> BriefingPriority.MEDIUM
        AiBriefingItem.Priority._3 -> BriefingPriority.LOW
    }
