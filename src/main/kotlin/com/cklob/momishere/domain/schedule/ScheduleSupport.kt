package com.cklob.momishere.domain.schedule

import com.cklob.momishere.domain.calendar.CALENDAR_MONTH_RANGE_LIMIT
import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.calendar.CreateCalendarEventReqDto
import com.cklob.momishere.domain.calendar.UpdateCalendarEventReqDto
import com.cklob.momishere.domain.calendar.calculateDueDates
import com.cklob.momishere.domain.calendar.findDueDate
import com.cklob.momishere.domain.calendar.isWithinMonthRange
import com.cklob.momishere.domain.routine.CreateRoutineReqDto
import com.cklob.momishere.domain.routine.RepeatDetail
import com.cklob.momishere.domain.routine.RoutineCategory
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** 한 번에 조회할 수 있는 날 수. 어느 두 달이든 들어간다. */
const val MAX_SCHEDULE_DAYS = 62L

/** routine_task.name의 길이. */
private const val MAX_REPEAT_TITLE_LENGTH = 50

/** 날짜순이고, 같은 날이면 시각이 없는 것부터 이른 순이다. */
fun scheduleOrder(zone: ZoneId): Comparator<ScheduleResDto> =
    compareBy(
        { it.date },
        {
            it.repeatTime
                ?.atDate(it.date)
                ?.atZone(zone)
                ?.toInstant() ?: it.startAt.takeUnless { _ -> it.allDay }
        },
        { it.kind },
        { it.id },
    )

fun requirePeriod(
    reqDto: ScheduleListReqDto,
    today: LocalDate,
): Pair<LocalDate, LocalDate> {
    val from = reqDto.from ?: throw badRequest("from은 필수입니다.")
    val to = reqDto.to ?: throw badRequest("to는 필수입니다.")
    if (to < from) throw badRequest("to는 from보다 앞설 수 없습니다.")
    if (to >= from.plusDays(MAX_SCHEDULE_DAYS)) throw badRequest("한 번에 ${MAX_SCHEDULE_DAYS}일까지 조회할 수 있습니다.")
    if (listOf(from, to).any { !isWithinMonthRange(YearMonth.from(it), YearMonth.from(today)) }) {
        throw badRequest("조회 가능한 범위는 현재 월 기준 전후 ${CALENDAR_MONTH_RANGE_LIMIT}개월입니다.")
    }
    return from to to
}

/**
 * 루틴의 예정일을 [from]부터 [to]까지 펼친다.
 * 밀린 예정일은 오늘로 옮기고 그 뒤도 오늘부터 센다. 완료와 미루기도 밀린 일을 지금부터 세기 때문이다.
 * 완료하면 예정일이 뒤로 넘어가므로, 오늘 완료한 것은 오늘에 따로 넣는다.
 */
fun toSchedules(
    routine: RoutineResDto,
    completedToday: Boolean,
    from: LocalDate,
    to: LocalDate,
    today: LocalDate,
    zone: ZoneId,
): List<ScheduleResDto> {
    val due = findDueDate(routine, zone)
    val upcoming = due?.let { calculateDueDates(routine, maxOf(it, today), from, to) }.orEmpty()
    val completed = listOf(today).filter { completedToday && it in from..to }
    return (completed + upcoming).distinct().map {
        val done = completedToday && it == today
        routine.toSchedule(date = it, completedToday = done, overdue = !done && it == today && due != null && due < today)
    }
}

fun RoutineResDto.toSchedule(
    date: LocalDate,
    completedToday: Boolean = false,
    overdue: Boolean = false,
) = ScheduleResDto(
    id = id,
    kind = ScheduleKind.REPEAT,
    title = name,
    date = date,
    allDay = true,
    location = location,
    repeat =
        when {
            weekdays.isNotEmpty() -> ScheduleRepeat.WEEKDAYS
            oneTime -> ScheduleRepeat.NONE
            else -> ScheduleRepeat.CYCLE
        },
    cycleDays = cycleDays,
    weekdays = weekdays.ifEmpty { null },
    category = category,
    completedToday = completedToday,
    overdue = overdue,
    repeatTime = repeatTime,
)

fun CalendarEventResDto.toSchedule(
    zone: ZoneId,
    from: LocalDate = LocalDate.MIN,
) = ScheduleResDto(
    id = id,
    kind = ScheduleKind.EVENT,
    title = title,
    date = maxOf(startAt.atZone(zone).toLocalDate(), from),
    startAt = startAt,
    endAt = endAt,
    allDay = allDay,
    location = location,
    repeat = ScheduleRepeat.NONE,
    completedAt = completedAt,
    externalId = externalId,
)

fun SaveScheduleReqDto.toCreateEvent(): CreateCalendarEventReqDto {
    val (startAt, endAt) = requireEventPeriod(this)
    return CreateCalendarEventReqDto(title, startAt, endAt, externalId, allDay, location)
}

fun SaveScheduleReqDto.toUpdateEvent(): UpdateCalendarEventReqDto {
    val (startAt, endAt) = requireEventPeriod(this)
    return UpdateCalendarEventReqDto(title, startAt, endAt, allDay, location)
}

fun SaveScheduleReqDto.toCreateRoutine(): CreateRoutineReqDto {
    requireRepeatFields(this)
    return CreateRoutineReqDto(title, category ?: RoutineCategory.OTHER, initialCycleDays = cycleDays, weekdays = weekdays)
}

fun SaveScheduleReqDto.toRepeatDetail() = RepeatDetail(repeatTime, location?.trim()?.ifEmpty { null })

private fun requireEventPeriod(reqDto: SaveScheduleReqDto): Pair<Instant, Instant> {
    requireRepeatDays(reqDto)
    if (reqDto.repeatTime != null) throw badRequest("repeatTime은 반복하는 일정에만 보낼 수 있습니다.")
    if (reqDto.startAt == null || reqDto.endAt == null) throw badRequest("반복하지 않는 일정에는 startAt과 endAt이 필요합니다.")
    return reqDto.startAt to reqDto.endAt
}

/** 저장하지 못하는 값을 조용히 버리면 회원은 적힌 줄 안다. */
fun requireRepeatFields(reqDto: SaveScheduleReqDto) {
    requireRepeatDays(reqDto)
    if (reqDto.repeat == ScheduleRepeat.NONE && (reqDto.repeatTime != null || reqDto.location != null)) {
        throw badRequest("한 번만 할 일에는 시각과 장소를 넣을 수 없습니다.")
    }
    if (listOf(reqDto.startAt, reqDto.endAt, reqDto.externalId).any { it != null }) {
        throw badRequest("이 일정에는 startAt, endAt, externalId를 보낼 수 없습니다. 반복하는 시각은 repeatTime으로 보내 주세요.")
    }
    if (reqDto.title.length > MAX_REPEAT_TITLE_LENGTH) throw badRequest("반복하는 일정의 title은 ${MAX_REPEAT_TITLE_LENGTH}자 이하여야 합니다.")
}

private fun requireRepeatDays(reqDto: SaveScheduleReqDto) {
    val matches =
        when (reqDto.repeat) {
            ScheduleRepeat.NONE -> reqDto.cycleDays == null && reqDto.weekdays == null
            ScheduleRepeat.CYCLE -> reqDto.cycleDays != null && reqDto.weekdays == null
            ScheduleRepeat.WEEKDAYS -> reqDto.cycleDays == null && reqDto.weekdays != null
        }
    if (!matches) throw badRequest("cycleDays는 repeat가 CYCLE일 때만, weekdays는 WEEKDAYS일 때만 보내야 합니다.")
}

private fun badRequest(message: String) = ExpectedException(message, HttpStatus.BAD_REQUEST)
