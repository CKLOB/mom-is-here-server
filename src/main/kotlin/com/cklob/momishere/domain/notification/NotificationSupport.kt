package com.cklob.momishere.domain.notification

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.global.ai.client.models.NagRequest
import java.time.LocalTime

/** start가 end보다 늦으면 자정을 넘기는 구간으로 본다 (예: 22:00~07:00). */
fun isWithinQuietHours(
    now: LocalTime,
    quietHoursStart: LocalTime?,
    quietHoursEnd: LocalTime?,
): Boolean {
    if (quietHoursStart == null || quietHoursEnd == null) return false
    return if (quietHoursStart <= quietHoursEnd) {
        now >= quietHoursStart && now < quietHoursEnd
    } else {
        now >= quietHoursStart || now < quietHoursEnd
    }
}

fun dailyLimitFor(intensity: NotificationIntensity): Int =
    when (intensity) {
        NotificationIntensity.LOW -> 1
        NotificationIntensity.MEDIUM -> 2
        NotificationIntensity.HIGH -> 4
    }

fun buildNaggingMessage(
    activityKey: String,
    intensity: NotificationIntensity,
): String =
    when (intensity) {
        NotificationIntensity.LOW -> "$activityKey, 시간 되면 살펴봐 주세요."
        NotificationIntensity.MEDIUM -> "$activityKey 할 때가 됐어요."
        NotificationIntensity.HIGH -> "$activityKey, 아직 안 하셨어요! 지금 확인해 주세요."
    }

fun NotificationIntensity.toNagIntensity() =
    when (this) {
        NotificationIntensity.LOW -> NagRequest.Intensity._1
        NotificationIntensity.MEDIUM -> NagRequest.Intensity._2
        NotificationIntensity.HIGH -> NagRequest.Intensity._3
    }

fun AiStyle.toNagStyle() =
    when (this) {
        AiStyle.GENTLE -> NagRequest.Style.GENTLE
        AiStyle.METICULOUS -> NagRequest.Style.THOROUGH
        AiStyle.CHEERFUL -> NagRequest.Style.CHEERFUL
        AiStyle.PRACTICAL -> NagRequest.Style.PRACTICAL
    }
