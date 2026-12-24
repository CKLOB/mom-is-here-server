package com.cklob.momishere.domain.calendar

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.pattern.nextDueAt
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.http.HttpStatus
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** 월간 캘린더 조회 허용 범위(현재 월 기준 전후 개월 수). */
const val CALENDAR_MONTH_RANGE_LIMIT = 12L

/** 연동하지 않은 회원의 직접 적은 일정도 AI에 쓰는 설정. 개인정보 안내에 연동하지 않아도 나간다고 적은 뒤에 켠다. */
@ConfigurationProperties(prefix = "ai.manual-events")
data class AiManualEventsProperties(
    val enabled: Boolean = false,
)

/** 연동을 켰고 동의도 있어야 실제로 캘린더 데이터를 쓴다. 둘 중 하나라도 아니면 수동 설정으로 대체한다. */
fun isCalendarIntegrated(
    syncEnabled: Boolean,
    consentAgreed: Boolean,
): Boolean = syncEnabled && consentAgreed

fun resolveTargetYearMonth(
    year: Int,
    month: Int,
): YearMonth {
    if (year !in Year.MIN_VALUE..Year.MAX_VALUE || month !in 1..12) {
        throw ExpectedException("올바르지 않은 연월입니다.", HttpStatus.BAD_REQUEST)
    }
    return YearMonth.of(year, month)
}

fun isWithinMonthRange(
    target: YearMonth,
    reference: YearMonth,
): Boolean {
    val minMonth = reference.minusMonths(CALENDAR_MONTH_RANGE_LIMIT)
    val maxMonth = reference.plusMonths(CALENDAR_MONTH_RANGE_LIMIT)
    return !target.isBefore(minMonth) && !target.isAfter(maxMonth)
}

/** [targetMonth] 안에 들어오는 집안일 예정일 목록을 [findDueDate]부터 센다. */
fun calculateChoreDueDatesInMonth(
    routine: RoutineResDto,
    targetMonth: YearMonth,
    zone: ZoneId,
): List<LocalDate> =
    findDueDate(routine, zone)
        ?.let { calculateDueDates(routine, it, targetMonth.atDay(1), targetMonth.atEndOfMonth()) }
        .orEmpty()

/** 루틴의 다음 예정일(nextDueAt, 없으면 lastCompletedAt + cycleDays). 정해지지 않았거나 끝낸 한 번만 할 일이면 null이다. */
fun findDueDate(
    routine: RoutineResDto,
    zone: ZoneId,
): LocalDate? {
    val cycleDays = routine.cycleDays?.takeIf { it > 0 }
    val dueAt =
        routine.nextDueAt
            ?: if (routine.lastCompletedAt != null && cycleDays != null) {
                nextDueAt(routine.lastCompletedAt, cycleDays)
            } else {
                null
            }
    return dueAt?.atZone(zone)?.toLocalDate()
}

/**
 * [anchorDate]를 첫 예정일로 보고 주기(cycleDays)나 요일(weekdays)로 반복해 [from]부터 [to]까지(둘 다 포함)의 예정일을 계산한다.
 * [anchorDate] 이전 날짜로는 역산하지 않는다.
 */
fun calculateDueDates(
    routine: RoutineResDto,
    anchorDate: LocalDate,
    from: LocalDate,
    to: LocalDate,
): List<LocalDate> {
    val cycleDays = routine.cycleDays?.takeIf { it > 0 }
    if (anchorDate.isAfter(to)) {
        return emptyList()
    }
    if (routine.weekdays.isNotEmpty()) {
        // 미룬 예정일은 반복 요일이 아닐 수 있어 따로 넣는다.
        return from
            .datesUntil(to.plusDays(1))
            .filter { it == anchorDate || (it.isAfter(anchorDate) && it.dayOfWeek in routine.weekdays) }
            .toList()
    }
    if (cycleDays == null) {
        return if (!anchorDate.isBefore(from)) listOf(anchorDate) else emptyList()
    }

    val cycleLong = cycleDays.toLong()
    val firstDate =
        if (!anchorDate.isBefore(from)) {
            anchorDate
        } else {
            val daysBetween = ChronoUnit.DAYS.between(anchorDate, from)
            val steps = (daysBetween + cycleLong - 1) / cycleLong
            anchorDate.plusDays(steps * cycleLong)
        }

    val dueDates = mutableListOf<LocalDate>()
    var current = firstDate
    while (!current.isAfter(to)) {
        dueDates.add(current)
        current = current.plusDays(cycleLong)
    }
    return dueDates
}

/**
 * 해당 월에 걸친 일정과 루틴 기반 집안일 예정일을 날짜별로 묶는다.
 * 일정은 시작한 날에 한 번만 넣고, 지난달부터 이어지면 1일에 넣는다. 앱이 이어지는 날을 펼쳐 그려서 날마다 넣으면 겹친다.
 * 일정과 집안일이 모두 없는 날은 생략하고 날짜 오름차순으로 정렬한다.
 */
fun assembleCalendarDays(
    targetMonth: YearMonth,
    events: List<CalendarEventResDto>,
    routines: List<RoutineResDto>,
    zone: ZoneId,
): List<CalendarDayResDto> {
    val monthStart = targetMonth.atDay(1)
    val monthEnd = targetMonth.atEndOfMonth()

    val eventsByDate =
        events
            .sortedBy { it.startAt }
            .groupBy { maxOf(it.startAt.atZone(zone).toLocalDate(), monthStart) }
            .filterKeys { !it.isAfter(monthEnd) }

    val choresByDate = mutableMapOf<LocalDate, MutableList<CalendarChoreResDto>>()
    for (routine in routines) {
        val dueDates = calculateChoreDueDatesInMonth(routine, targetMonth, zone)
        for (dueDate in dueDates) {
            choresByDate
                .getOrPut(dueDate) { mutableListOf() }
                .add(
                    CalendarChoreResDto(
                        routineId = routine.id,
                        title = routine.name,
                        dueDate = dueDate,
                        cycleDays = routine.cycleDays,
                        category = routine.category,
                    ),
                )
        }
    }

    val dates = (eventsByDate.keys + choresByDate.keys).sorted()
    return dates.map { date ->
        CalendarDayResDto(
            date = date,
            events = eventsByDate[date].orEmpty(),
            chores = choresByDate[date].orEmpty().sortedBy { it.routineId },
        )
    }
}

private val HOUR_MINUTE = DateTimeFormatter.ofPattern("HH:mm")

/** 일정 전 알림을 보낼 일정인지. 완료한 일정은 알리지 않는다. 종일 일정은 아침 알림이 알린다. 예전 앱은 종일 일정을 표시 없이 0시 시작으로 보낸다. */
fun isRemindable(
    event: CalendarEvent,
    now: Instant,
    zone: ZoneId,
): Boolean =
    event.completedAt == null &&
        !event.allDay &&
        event.startAt.isAfter(now) &&
        event.startAt.atZone(zone).toLocalTime() != LocalTime.MIDNIGHT

/** 조용한 시간이 끝난 뒤 늦게 보내기도 해서 남은 시간 대신 시작 시각을 말한다. [weather]는 일정 장소가 아니라 회원이 설정한 지역의 것이다. */
fun eventReminderMessage(
    title: String,
    startAt: Instant,
    weather: WeatherForecast?,
    zone: ZoneId,
    language: MemberLanguage,
): String {
    val time = startAt.atZone(zone).format(HOUR_MINUTE)
    val event =
        when (language) {
            MemberLanguage.KO -> "${time}에 '$title' 일정이 있어요."
            MemberLanguage.EN -> "$title starts at $time."
            MemberLanguage.JA -> "${time}に「$title」の予定があります。"
        }
    if (weather == null) return event
    val sky = "${localizeWeatherSummary(weather.summary, language)} ${weather.temperatureCelsius}°C"
    val rain = weather.precipitationProbability
    val line =
        when (language) {
            MemberLanguage.KO -> "우리 동네 날씨: $sky" + (rain?.let { ", 강수확률 $it%" } ?: "")
            MemberLanguage.EN -> "Weather in your area: $sky" + (rain?.let { ", $it% chance of rain" } ?: "")
            MemberLanguage.JA -> "お住まいの地域の天気: $sky" + (rain?.let { "、降水確率$it%" } ?: "")
        }
    return "$event\n$line"
}
