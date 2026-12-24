package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.context.toKstDate
import org.springframework.stereotype.Component
import java.time.Clock

@Component
class EventOrTaskPicker(
    private val eventActions: EventActions,
    private val taskActions: TaskActions,
    private val clock: Clock = Clock.systemUTC(),
) {
    /**
     * AI는 회원의 목록을 몰라 "모임 미뤄 줘"의 모임이 일정인지 할 일인지 자주 틀린다. 실제로 있는 쪽의 종류를 고른다.
     * 할 일의 이름은 UPDATE_TASK로 바꾸므로, 여기서 시각이나 새 이름을 말했으면 일정이다. 시각만 바꾸라는 말은 [pickTimeChange]가 고른다.
     * 캘린더 동의가 없으면 일정은 없는 것으로 본다.
     */
    fun pick(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
    ): ActionKind {
        val title = command.title
        if (kind == ActionKind.COMPLETE_TASK && title != null) return pickCompletion(memberId, title, command)
        if (title != null && command.changesOnlyTime() && (kind == ActionKind.UPDATE_EVENT || kind == ActionKind.UPDATE_TASK)) {
            return pickTimeChange(memberId, title, kind, command)
        }
        if (title == null || (kind != ActionKind.UPDATE_EVENT && kind != ActionKind.POSTPONE_TASK)) return kind
        val onlyDate = listOf(command.time, command.newTime, command.endTime, command.newTitle).all { it == null }
        if (kind == ActionKind.UPDATE_EVENT && (!onlyDate || command.newDate == null)) return kind
        val events = matchByTitle(title, eventActions.findEvents(memberId, command).orEmpty()) { it.name() }
        val tasks = matchByTitle(title, taskActions.findTasks(memberId)) { it.name() }
        if (!onlyDate) return if (events.isEmpty() && tasks.isNotEmpty()) kind else ActionKind.UPDATE_EVENT
        val own = if (kind == ActionKind.UPDATE_EVENT) events else tasks
        // 이름이 똑같은 것이 시킨 종류에만 있으면 다른 종류에 비슷한 이름이 있어도 묻지 않는다.
        if (own.isNotEmpty() && own.containsAll(matchByTitle(title, tasks + events) { it.name() })) return kind
        val dueTasks = tasks.filter { command.date == null || it.due() == command.date }
        return when {
            events.isEmpty() -> if (dueTasks.isEmpty()) kind else ActionKind.POSTPONE_TASK
            dueTasks.isEmpty() -> ActionKind.UPDATE_EVENT
            else -> {
                val text = "'$title' 할 일과 일정이 모두 있어요. 어느 것인지 알려 주세요."
                throw ActionStop(
                    ActionStatus.AMBIGUOUS,
                    text,
                    ActionText(clock.nowMillis().toKstDate()).candidates(dueTasks + events),
                )
            }
        }
    }

    /** 날짜를 말했으면 하루만 바꾸라는 말일 수 있어, 모든 날이 바뀌는 반복으로 보지 않는다. */
    private fun ParsedCommand.changesOnlyTime() =
        newTime != null && listOf(date, time, newDate, endTime, newTitle, repeatDays, weekdays).all { it == null }

    /** 시킨 종류에 있으면 그대로 두고, 없을 때만 다른 종류를 본다. 한 번만 할 일은 시각이 없어 반복만 본다. */
    private fun pickTimeChange(
        memberId: Long,
        title: String,
        kind: ActionKind,
        command: ParsedCommand,
    ): ActionKind {
        val hasEvent = matchByTitle(title, eventActions.findEvents(memberId, command).orEmpty()) { it.name() }.isNotEmpty()
        val tasks = matchByTitle(title, taskActions.findTasks(memberId)) { it.name() }
        return when {
            kind == ActionKind.UPDATE_EVENT && !hasEvent && tasks.any { it.task?.oneTime == false } -> ActionKind.UPDATE_TASK
            kind == ActionKind.UPDATE_TASK && tasks.isEmpty() && hasEvent -> ActionKind.UPDATE_EVENT
            else -> kind
        }
    }

    /** 다 했다는 말은 할 일에서 먼저 찾고, 없을 때만 일정에서 찾는다. 둘 다 없으면 할 일을 찾지 못한 것으로 답한다. */
    private fun pickCompletion(
        memberId: Long,
        title: String,
        command: ParsedCommand,
    ): ActionKind {
        val hasTask = matchByTitle(title, taskActions.findTasks(memberId)) { it.name() }.isNotEmpty()
        return if (hasTask || eventActions.findCompletable(memberId, command).isNullOrEmpty()) {
            ActionKind.COMPLETE_TASK
        } else {
            ActionKind.COMPLETE_EVENT
        }
    }
}
