package com.cklob.momishere.domain.briefing

import com.cklob.momishere.domain.calendar.WeatherForecast
import java.time.Instant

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
