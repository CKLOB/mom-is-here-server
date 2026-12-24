package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.context.toKstDate
import com.cklob.momishere.domain.routine.CreateRoutineReqDto
import com.cklob.momishere.domain.routine.PostponeRoutineReqDto
import com.cklob.momishere.domain.routine.RepeatDetail
import com.cklob.momishere.domain.routine.RoutineCategory
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.domain.routine.UpdateRoutineReqDto
import jakarta.validation.Validator
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

@Component
class TaskActions(
    private val routineService: RoutineService,
    private val validator: Validator,
    private val clock: Clock = Clock.systemUTC(),
) : ActionHandler {
    override val type = ActionTargetType.TASK

    /**
     * 할 일의 날짜는 예정일이다. 반복하는 일이라 "오늘 빨래했어"의 오늘이 예정일과 다를 수 있어, 이름이 맞는 것이 여럿일 때만 좁히는 데 쓴다.
     * 이름 없이 모두라고 하면 그날(말하지 않았으면 오늘)까지인 것만 고르고, 지울 때 날짜가 없으면 전부다.
     */
    override fun find(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
    ): List<ActionTarget> {
        val tasks = findTasks(memberId)
        if (command.title == null) {
            val until = command.date ?: today().takeIf { !kind.isDelete() } ?: return tasks
            return tasks.filter { target -> target.due()?.let { it <= until } == true }
        }
        val named = matchByTitle(command.title, tasks) { it.name() }
        if (named.size < 2 || command.all || command.date == null) return named
        return named.filter { it.due() == command.date }.ifEmpty { named }
    }

    fun findTasks(memberId: Long): List<ActionTarget> = routineService.listRoutines(memberId).map { it.toTarget() }

    override fun findCurrent(
        memberId: Long,
        target: ActionTarget,
    ) = target.task?.let { routineService.findRoutine(memberId, it.id) }?.toTarget()

    override fun prepare(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
        target: ActionTarget?,
    ): () -> ActionStep {
        val task = target?.task
        return when {
            task == null -> prepareAdd(memberId, command)
            kind == ActionKind.POSTPONE_TASK -> {
                val days = postponeDays(task, command)
                ({ ActionStep(target, routineService.postponeRoutine(memberId, task.id, days).toTarget()) })
            }
            kind == ActionKind.UPDATE_TASK -> {
                val reqDto = toUpdate(task, command)
                // 시각과 장소는 함께 바뀌므로 지금 장소를 다시 넣는다.
                val detail = command.newTime?.let { RepeatDetail(requireMinute(it), target.taskLocation) }
                ({ ActionStep(target, routineService.updateRoutine(memberId, task.id, reqDto, detail).toTarget()) })
            }
            kind == ActionKind.COMPLETE_TASK -> (
                {
                    ActionStep(target, routineService.completeRoutine(memberId, task.id, clock.nowMillis()).toTarget())
                }
            )
            else -> (
                {
                    routineService.deleteRoutine(memberId, task.id)
                    ActionStep(before = target)
                }
            )
        }
    }

    private fun prepareAdd(
        memberId: Long,
        command: ParsedCommand,
    ): () -> ActionStep {
        val title = command.requireTitle()
        val date = command.date
        val today = today()
        if (date != null && date < today) throw ActionStop(ActionStatus.INVALID, "지난 날짜로는 할 일을 추가할 수 없어요.")
        val once = CreateRoutineReqDto(name = title, category = RoutineCategory.OTHER, dueOn = date ?: today)
        val (repeatDays, weekdays) = command.repeatDays to command.weekdays
        if (repeatDays == null && weekdays == null) {
            val reqDto = validator.requireValid(once)
            return { ActionStep(after = routineService.createRoutine(memberId, reqDto).toTarget()) }
        }
        if (repeatDays != null && weekdays != null) {
            throw ActionStop(ActionStatus.INVALID, "며칠마다 반복할지와 요일 중 하나만 정할 수 있어요.")
        }
        repeatDays?.let(::requireRepeatable)
        val reqDto = validator.requireValid(once.copy(initialCycleDays = repeatDays, weekdays = weekdays, dueOn = null))
        val detail = RepeatDetail(command.time?.let(::requireMinute), command.location)
        return { ActionStep(after = addRepeating(memberId, reqDto, detail, date).toTarget()) }
    }

    private fun addRepeating(
        memberId: Long,
        reqDto: CreateRoutineReqDto,
        detail: RepeatDetail,
        date: LocalDate?,
    ): RoutineResDto {
        val routine = routineService.createRoutine(memberId, reqDto, detail)
        val due = routine.nextDueAt?.toKstDate()
        if (date == null || due == null) return routine
        // 요일을 말했으면 말한 날짜부터 처음 오는 그 요일이다. 말한 요일이 아닌 날에 시작하지 않는다.
        val first =
            reqDto.weekdays?.let { days -> generateSequence(maxOf(date, due)) { it.plusDays(1) }.first { it.dayOfWeek in days } } ?: date
        if (first == due) return routine
        // 음수면 뒤로 옮긴다. 미루기로 옮기면 회원이 미루지 않은 기록이 남는다.
        return routineService.advanceRoutine(memberId, routine.id, ChronoUnit.DAYS.between(first, due).toInt())
    }

    private fun toUpdate(
        task: RoutineResDto,
        command: ParsedCommand,
    ): UpdateRoutineReqDto {
        if (command.weekdays != null) throw ActionStop(ActionStatus.NOT_ALLOWED, "반복하는 요일은 말로 바꿀 수 없어요. 앱에서 바꿔 주세요.")
        if (command.newTitle == null && command.repeatDays == null && command.newTime == null) throw nothingToChange()
        if (command.newTime != null && task.oneTime && command.repeatDays == null) {
            throw ActionStop(ActionStatus.NOT_ALLOWED, "'${task.name}' 할 일은 한 번만 하는 일이라 시각을 정할 수 없어요.")
        }
        command.repeatDays?.let(::requireRepeatable)
        return validator.requireValid(UpdateRoutineReqDto(name = command.newTitle, cycleDays = command.repeatDays))
    }

    private fun requireRepeatable(repeatDays: Int) {
        if (repeatDays < 1) throw ActionStop(ActionStatus.INVALID, "며칠마다 반복할지는 1일 이상이어야 해요.")
    }

    private fun requireMinute(time: LocalTime): LocalTime =
        time.takeIf { it == it.truncatedTo(ChronoUnit.MINUTES) } ?: throw ActionStop(ActionStatus.INVALID, "시각이 올바르지 않아요.")

    private fun postponeDays(
        task: RoutineResDto,
        command: ParsedCommand,
    ): Int {
        val newDate = command.newDate ?: throw ActionStop(ActionStatus.INVALID, "언제로 미룰지 날짜를 알려 주세요.")
        val today = today()
        // 이미 밀린 할 일은 서비스가 지금부터 센다.
        val from = maxOf(task.nextDueAt?.toKstDate() ?: today, today)
        if (newDate <= from) {
            throw ActionStop(ActionStatus.INVALID, "'${task.name}' 할 일은 ${ActionText(today).date(from)} 뒤로만 미룰 수 있어요.")
        }
        return validator.requireValid(PostponeRoutineReqDto(ChronoUnit.DAYS.between(from, newDate).toInt())).days
    }

    override fun revert(
        memberId: Long,
        step: ActionStep,
        executedAt: Instant,
    ) {
        val before = step.before?.let { it.task?.copy(repeatTime = it.taskRepeatTime, location = it.taskLocation) }
        val after = step.after?.task
        when {
            before == null -> routineService.deleteRoutine(memberId, requireNotNull(after).id)
            after == null -> routineService.restoreRoutine(memberId, before)
            before.name != after.name ||
                before.cycleDays != after.cycleDays ||
                before.weekdays != after.weekdays ||
                before.repeatTime != step.after.taskRepeatTime -> routineService.restoreRepeat(memberId, before)
            else -> routineService.restoreSchedule(memberId, after.id, before, executedAt)
        }
    }

    private fun today(): LocalDate = clock.nowMillis().toKstDate()
}

fun ActionTarget.due(): LocalDate? = task?.nextDueAt?.toKstDate()
