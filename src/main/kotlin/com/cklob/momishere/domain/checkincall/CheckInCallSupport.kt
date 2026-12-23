package com.cklob.momishere.domain.checkincall

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.notification.isWithinQuietHours
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Objects
import kotlin.random.Random

fun validateCheckInCallSetting(reqDto: UpdateCheckInCallSettingReqDto) {
    val start = requireNotNull(reqDto.preferredWindowStart)
    val end = requireNotNull(reqDto.preferredWindowEnd)
    if (!start.isBefore(end)) {
        throw ExpectedException("선호 시간대 시작 시각은 종료 시각보다 빨라야 합니다.", HttpStatus.BAD_REQUEST)
    }

    val quietStart = reqDto.quietHoursStart
    val quietEnd = reqDto.quietHoursEnd
    if ((quietStart == null) != (quietEnd == null)) {
        throw ExpectedException("방해 금지 시간의 시작과 끝을 모두 입력해 주세요.", HttpStatus.BAD_REQUEST)
    }
    if (quietStart != null && quietEnd != null && quietStart == quietEnd) {
        throw ExpectedException("방해 금지 시작과 종료 시각은 달라야 합니다.", HttpStatus.BAD_REQUEST)
    }
}

/**
 * 회원과 날짜를 시드로 선호 시간대 [windowStart, windowEnd) 안의 분 단위 무작위 시각을 결정한다.
 * 같은 날 스케줄러가 여러 번 돌아도 동일한 예정 시각을 얻는다.
 */
fun scheduledTimeFor(
    memberId: Long,
    date: LocalDate,
    windowStart: LocalTime,
    windowEnd: LocalTime,
): LocalTime {
    val totalMinutes = ChronoUnit.MINUTES.between(windowStart, windowEnd).toInt()
    if (totalMinutes <= 1) return windowStart
    val seed = Objects.hash(memberId, date.toEpochDay()).toLong()
    val offsetMinutes = Random(seed).nextInt(totalMinutes)
    return windowStart.plusMinutes(offsetMinutes.toLong())
}

fun isFrequencySatisfied(
    frequency: CheckInCallFrequency,
    lastScheduledDate: LocalDate?,
    today: LocalDate,
): Boolean {
    if (lastScheduledDate == null) return true
    val daysSince = ChronoUnit.DAYS.between(lastScheduledDate, today)
    return daysSince >= frequency.intervalDays
}

fun isCheckInCallDue(
    setting: CheckInCallSetting,
    now: Instant,
    zoneId: ZoneId,
    lastScheduledDate: LocalDate?,
    alreadyCalledToday: Boolean,
): Boolean {
    if (!setting.enabled) return false
    if (alreadyCalledToday) return false
    if (setting.snoozeUntil?.isAfter(now) == true) return false

    val localNow = now.atZone(zoneId)
    val today = localNow.toLocalDate()
    val nowTime = localNow.toLocalTime()

    if (!isFrequencySatisfied(setting.frequency, lastScheduledDate, today)) return false
    if (isWithinQuietHours(nowTime, setting.quietHoursStart, setting.quietHoursEnd)) return false
    if (!setting.preferredWindowStart.isBefore(setting.preferredWindowEnd)) return false

    val targetTime = scheduledTimeFor(setting.memberId, today, setting.preferredWindowStart, setting.preferredWindowEnd)
    return !nowTime.isBefore(targetTime) && nowTime.isBefore(setting.preferredWindowEnd)
}

fun missedCallMessage(language: MemberLanguage): String =
    when (language) {
        MemberLanguage.KO -> "안부 전화를 놓쳤어요. 이야기하고 싶을 때 엄빠 AI에게 먼저 전화해 보세요."
        MemberLanguage.EN -> "You missed a check-in call. Call your AI parent whenever you want to talk."
        MemberLanguage.JA -> "見守りコールに出られませんでした。話したいときにAIの親へ電話してみてください。"
    }
