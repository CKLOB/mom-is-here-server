package com.cklob.momishere.domain.briefing

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.auth.MemberLanguage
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
    language: MemberLanguage = MemberLanguage.KO,
): String {
    val overdue = nextDueAt.isBefore(now)
    return when (language) {
        MemberLanguage.KO -> if (overdue) "$routineName 할 때를 놓쳤어요." else "$routineName 할 때가 오늘이에요."
        MemberLanguage.EN -> if (overdue) "You missed $routineName." else "$routineName is due today."
        MemberLanguage.JA -> if (overdue) "${routineName}の予定を過ぎました。" else "今日は${routineName}の日です。"
    }
}

fun calendarReason(
    eventTitle: String,
    language: MemberLanguage = MemberLanguage.KO,
): String =
    when (language) {
        MemberLanguage.KO -> "오늘 일정이 있어요: $eventTitle"
        MemberLanguage.EN -> "Today's event: $eventTitle"
        MemberLanguage.JA -> "今日の予定があります: $eventTitle"
    }

fun todayWeatherTitle(language: MemberLanguage = MemberLanguage.KO): String =
    when (language) {
        MemberLanguage.KO -> "오늘 날씨"
        MemberLanguage.EN -> "Today's Weather"
        MemberLanguage.JA -> "今日の天気"
    }

fun weatherReason(
    forecast: WeatherForecast,
    language: MemberLanguage = MemberLanguage.KO,
): String =
    when (language) {
        MemberLanguage.KO -> "오늘 날씨: ${forecast.summary}, ${forecast.temperatureCelsius}°C"
        MemberLanguage.EN -> "Today's weather: ${forecast.summary}, ${forecast.temperatureCelsius}°C"
        MemberLanguage.JA -> "今日の天気: ${forecast.summary}、${forecast.temperatureCelsius}°C"
    }

fun AiStyle.toBriefingStyle() =
    when (this) {
        AiStyle.GENTLE -> BriefingRequest.Style.GENTLE
        AiStyle.METICULOUS -> BriefingRequest.Style.THOROUGH
        AiStyle.CHEERFUL -> BriefingRequest.Style.CHEERFUL
        AiStyle.PRACTICAL -> BriefingRequest.Style.PRACTICAL
    }

/** 요약 문구에서 대표 날씨를 고른다. 모르는 문구는 틀린 값을 보내지 않도록 null이다. */
fun WeatherForecast.toAiWeather(): Weather? {
    val lower = summary.lowercase()
    val condition =
        when {
            "눈" in summary || "snow" in lower || "雪" in summary -> Weather.Condition.SNOW
            "비" in summary || "소나기" in summary || "rain" in lower || "shower" in lower || "雨" in summary -> Weather.Condition.RAIN
            "흐림" in summary || "구름" in summary || "cloud" in lower || "曇" in summary -> Weather.Condition.CLOUDY
            "맑" in summary || "clear" in lower || "晴" in summary -> Weather.Condition.CLEAR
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
