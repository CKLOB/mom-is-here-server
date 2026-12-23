package com.cklob.momishere.domain.calendar

import com.cklob.momishere.domain.pattern.nextDueAt
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** 월간 캘린더 조회 허용 범위(현재 월 기준 전후 개월 수). */
const val CALENDAR_MONTH_RANGE_LIMIT = 12L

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

/**
 * 루틴의 예정일(nextDueAt, 없으면 lastCompletedAt + cycleDays)과 주기(cycleDays)를 기준으로
 * [targetMonth] 안에 들어오는 집안일 예정일 목록을 계산한다.
 * 요일 반복이면 기준 예정일 뒤로 그 요일마다 예정일이 된다.
 * 기준 예정일 이전 날짜로는 역산하지 않는다.
 */
fun calculateChoreDueDatesInMonth(
    routine: RoutineResDto,
    targetMonth: YearMonth,
    zone: ZoneId,
): List<LocalDate> {
    val cycleDays = routine.cycleDays?.takeIf { it > 0 }
    val anchorInstant =
        routine.nextDueAt
            ?: if (routine.lastCompletedAt != null && cycleDays != null) {
                nextDueAt(routine.lastCompletedAt, cycleDays)
            } else {
                null
            }
            ?: return emptyList()

    val anchorDate = anchorInstant.atZone(zone).toLocalDate()
    val monthStart = targetMonth.atDay(1)
    val monthEnd = targetMonth.atEndOfMonth()

    if (anchorDate.isAfter(monthEnd)) {
        return emptyList()
    }
    if (routine.weekdays.isNotEmpty()) {
        // 미룬 예정일은 반복 요일이 아닐 수 있어 따로 넣는다.
        return (1..targetMonth.lengthOfMonth())
            .map(targetMonth::atDay)
            .filter { it == anchorDate || (it.isAfter(anchorDate) && it.dayOfWeek in routine.weekdays) }
    }
    if (cycleDays == null) {
        return if (!anchorDate.isBefore(monthStart)) listOf(anchorDate) else emptyList()
    }

    val cycleLong = cycleDays.toLong()
    val firstDate =
        if (!anchorDate.isBefore(monthStart)) {
            anchorDate
        } else {
            val daysBetween = ChronoUnit.DAYS.between(anchorDate, monthStart)
            val steps = (daysBetween + cycleLong - 1) / cycleLong
            anchorDate.plusDays(steps * cycleLong)
        }

    val dueDates = mutableListOf<LocalDate>()
    var current = firstDate
    while (!current.isAfter(monthEnd)) {
        dueDates.add(current)
        current = current.plusDays(cycleLong)
    }
    return dueDates
}

/**
 * 해당 월의 일정과 루틴 기반 집안일 예정일을 날짜별로 묶는다.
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
            .groupBy { it.startAt.atZone(zone).toLocalDate() }
            .filterKeys { !it.isBefore(monthStart) && !it.isAfter(monthEnd) }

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
