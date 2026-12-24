package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.context.KST
import com.cklob.momishere.domain.ai.context.toKstDate
import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.calendar.CalendarEventSource
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.calendar.CreateCalendarEventReqDto
import com.cklob.momishere.domain.calendar.UpdateCalendarEventReqDto
import jakarta.validation.Validator
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

private val DEFAULT_EVENT_LENGTH: Duration = Duration.ofHours(1)

/** 날짜 없이 다 했다고 하면 오늘과 지난 며칠까지의 일정만 본다. */
private const val COMPLETABLE_DAYS = 3L

/** 먼저 시작해 이어지는 여러 날 일정을 이만큼 앞에서부터 찾는다. */
private const val LONGEST_EVENT_DAYS = 31L

private const val CALENDAR_BLOCKED = "캘린더 연동과 동의가 있어야 일정을 찾아 바꿀 수 있어요."
private const val DEVICE_BLOCKED = "휴대폰 캘린더에서 온 일정은 여기서 바꿔도 다음 동기화에 되돌아가요. 휴대폰 캘린더에서 바꿔 주세요."

@Component
class EventActions(
    private val calendarService: CalendarService,
    private val validator: Validator,
    private val clock: Clock = Clock.systemUTC(),
) : ActionHandler {
    override val type = ActionTargetType.EVENT

    override fun isNamed(command: ParsedCommand) = super.isNamed(command) || command.date != null

    override fun find(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
    ): List<ActionTarget> {
        val completes = kind == ActionKind.COMPLETE_EVENT
        val events =
            (if (completes) findCompletable(memberId, command) else findEvents(memberId, command))
                ?: throw ActionStop(ActionStatus.NOT_ALLOWED, CALENDAR_BLOCKED)
        return if (completes || command.title == null) events else matchByTitle(command.title, events) { it.name() }
    }

    /** 말한 날, 말하지 않았으면 오늘부터 1년 안에 시작하는 일정. AI에 쓸 수 있는 일정이 없는 회원이면 null이다. */
    fun findEvents(
        memberId: Long,
        command: ParsedCommand,
    ): List<ActionTarget>? {
        val from = command.date ?: clock.nowMillis().toKstDate()
        val to = command.date?.plusDays(1) ?: from.plusYears(1)
        return calendarService
            .findEvents(memberId, instantAt(from, LocalTime.MIDNIGHT), instantAt(to, LocalTime.MIDNIGHT))
            ?.filter { command.time == null || (!it.allDay && it.startAt.toKstTime() == command.time) }
            ?.map { it.toTarget() }
    }

    /**
     * 다 했다는 말에 맞는 일정. 앞날의 일정과 이미 완료한 일정은 보지 않는다. AI에 쓸 수 있는 일정이 없는 회원이면 null이다.
     * 날짜를 말했으면 그날 걸친 것만 본다. 말하지 않았으면 오늘과 지난 [COMPLETABLE_DAYS]일에 걸친 것이고, 여럿이면 오늘 것을 먼저 고른다.
     */
    fun findCompletable(
        memberId: Long,
        command: ParsedCommand,
    ): List<ActionTarget>? {
        val today = clock.nowMillis().toKstDate()
        val day = command.date ?: today
        if (day > today) return emptyList()
        val since = instantAt(command.date ?: today.minusDays(COMPLETABLE_DAYS), LocalTime.MIDNIGHT)
        val events =
            calendarService.findEvents(
                memberId,
                instantAt(day.minusDays(LONGEST_EVENT_DAYS), LocalTime.MIDNIGHT),
                instantAt(day.plusDays(1), LocalTime.MIDNIGHT),
            ) ?: return null
        val named = matchByTitle(command.requireTitle(), events.filter { it.completedAt == null && it.reaches(since) }) { it.title }
        val found = if (command.all) named else named.filter { it.reaches(instantAt(day, LocalTime.MIDNIGHT)) }.ifEmpty { named }
        return found.map { it.toTarget() }
    }

    private fun CalendarEventResDto.reaches(from: Instant): Boolean = startAt >= from || endAt > from

    override fun findCurrent(
        memberId: Long,
        target: ActionTarget,
    ) = target.event?.let { calendarService.findEvent(memberId, it.id) }?.toTarget()

    override fun prepare(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
        target: ActionTarget?,
    ): () -> ActionStep {
        val event = target?.event ?: return prepareAdd(memberId, command)
        // 완료는 일정의 내용을 바꾸지 않고 동기화해도 남으므로 휴대폰 일정도 된다.
        if (kind == ActionKind.COMPLETE_EVENT) {
            return { ActionStep(target, calendarService.changeCompletion(memberId, event.id, clock.nowMillis()).toTarget()) }
        }
        if (event.externalId != null) throw ActionStop(ActionStatus.NOT_ALLOWED, DEVICE_BLOCKED)
        if (kind.isDelete()) {
            return {
                calendarService.deleteEvent(memberId, event.id)
                ActionStep(before = target)
            }
        }
        val reqDto = toUpdate(event, command)
        return { ActionStep(target, calendarService.updateEvent(memberId, event.id, reqDto).toTarget()) }
    }

    private fun prepareAdd(
        memberId: Long,
        command: ParsedCommand,
    ): () -> ActionStep {
        val title = command.requireTitle()
        val date = command.date ?: throw ActionStop(ActionStatus.INVALID, "날짜를 알려 주세요.")
        val time = command.time ?: throw ActionStop(ActionStatus.INVALID, "시각을 알려 주세요.")
        val startAt = instantAt(date, time)
        val endAt = command.endTime?.let { instantAt(date, it) } ?: (startAt + DEFAULT_EVENT_LENGTH)
        val reqDto = validator.requireValid(CreateCalendarEventReqDto(title, startAt, endAt, location = command.location))
        return { ActionStep(after = calendarService.addEvent(memberId, reqDto).toTarget()) }
    }

    /** 말하지 않은 값은 그대로 두고, 시작을 옮기면 끝도 같은 길이만큼 옮긴다. */
    private fun toUpdate(
        event: CalendarEventResDto,
        command: ParsedCommand,
    ): UpdateCalendarEventReqDto {
        if (listOf(command.newTitle, command.newDate, command.newTime, command.endTime).all { it == null }) {
            throw ActionStop(ActionStatus.INVALID, "무엇을 어떻게 바꿀지 알려 주세요.")
        }
        val allDay = event.allDay && command.newTime == null && command.endTime == null
        val date = command.newDate ?: event.startAt.toKstDate()
        val startAt = instantAt(date, command.newTime ?: event.startAt.atZone(KST).toLocalTime())
        val length = if (event.allDay && !allDay) DEFAULT_EVENT_LENGTH else Duration.between(event.startAt, event.endAt)
        return validator.requireValid(
            UpdateCalendarEventReqDto(
                title = command.newTitle ?: event.title,
                startAt = startAt,
                endAt = command.endTime?.let { instantAt(date, it) } ?: (startAt + length),
                allDay = allDay,
                location = event.location,
            ),
        )
    }

    override fun revert(
        memberId: Long,
        step: ActionStep,
        executedAt: Instant,
    ) {
        val before = step.before?.event
        val after = step.after?.event
        if (before == null) {
            calendarService.deleteEvent(memberId, requireNotNull(after).id)
            return
        }
        val restored =
            when (after) {
                // 완료만 한 것이다. 휴대폰 일정은 내용을 고칠 수 없다.
                before -> after
                null -> calendarService.addEvent(memberId, toCreate(before))
                else -> {
                    val reqDto = UpdateCalendarEventReqDto(before.title, before.startAt, before.endAt, before.allDay, before.location)
                    calendarService.updateEvent(memberId, after.id, reqDto)
                }
            }
        calendarService.changeCompletion(memberId, restored.id, step.before.eventCompletedAt)
    }

    private fun toCreate(event: CalendarEventResDto) =
        CreateCalendarEventReqDto(
            title = event.title,
            startAt = event.startAt,
            endAt = event.endAt,
            allDay = event.allDay,
            location = event.location,
        )

    override fun blockedReason(
        memberId: Long,
        targets: List<ActionTarget>,
    ) = CALENDAR_BLOCKED.takeUnless {
        targets.map { it.event?.source ?: CalendarEventSource.DEVICE }.distinct().all { calendarService.canUseForAi(memberId, it) }
    }

    private fun instantAt(
        date: LocalDate,
        time: LocalTime,
    ): Instant = date.atTime(time).atZone(KST).toInstant()
}
