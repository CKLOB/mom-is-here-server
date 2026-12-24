package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.context.KST
import com.cklob.momishere.domain.ai.context.toKstDate
import com.cklob.momishere.domain.calendar.CalendarEventResDto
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
        val events = findEvents(memberId, command) ?: throw ActionStop(ActionStatus.NOT_ALLOWED, CALENDAR_BLOCKED)
        return if (command.title == null) events else matchByTitle(command.title, events) { it.name() }
    }

    /** 말한 날, 말하지 않았으면 오늘부터 1년 안에 시작하는 일정. 캘린더 연동이나 동의가 없으면 null이다. */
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
        val reqDto = validator.requireValid(CreateCalendarEventReqDto(title, startAt, endAt))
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
        } else if (after == null) {
            val reqDto =
                CreateCalendarEventReqDto(
                    title = before.title,
                    startAt = before.startAt,
                    endAt = before.endAt,
                    allDay = before.allDay,
                    location = before.location,
                )
            calendarService.addEvent(memberId, reqDto)
        } else {
            val reqDto = UpdateCalendarEventReqDto(before.title, before.startAt, before.endAt, before.allDay, before.location)
            calendarService.updateEvent(memberId, after.id, reqDto)
        }
    }

    override fun blockedReason(memberId: Long) = CALENDAR_BLOCKED.takeUnless { calendarService.isIntegrated(memberId) }

    private fun instantAt(
        date: LocalDate,
        time: LocalTime,
    ): Instant = date.atTime(time).atZone(KST).toInstant()
}
