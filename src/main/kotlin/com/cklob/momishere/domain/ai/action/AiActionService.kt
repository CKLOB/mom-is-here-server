package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.context.KST
import com.cklob.momishere.domain.ai.context.toKstDate
import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.calendar.CreateCalendarEventReqDto
import com.cklob.momishere.domain.calendar.UpdateCalendarEventReqDto
import com.cklob.momishere.domain.routine.CreateRoutineReqDto
import com.cklob.momishere.domain.routine.PostponeRoutineReqDto
import com.cklob.momishere.domain.routine.RoutineCategory
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.domain.shopping.CreateOwnedItemReqDto
import com.cklob.momishere.domain.shopping.CreateShoppingItemReqDto
import com.cklob.momishere.domain.shopping.ShoppingService
import com.cklob.momishere.global.exception.ExpectedException
import jakarta.validation.Validator
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** 말로 시킨 일 설정. [token]은 AI 서비스가 통화 중에 server를 부를 때 쓰는 비밀값이고, 비어 있으면 그 경로를 항상 거절한다. */
@ConfigurationProperties(prefix = "ai.actions")
data class AiActionProperties(
    val enabled: Boolean = false,
    val token: String = "",
) {
    /** 통화에서도 쓸 수 있는지. 비밀값이 없으면 통화에서 온 요청을 모두 거절하므로 켜지 않은 것과 같다. */
    val usableInCalls: Boolean get() = enabled && token.isNotBlank()
}

/** AI가 "응"과 "취소해 줘"를 명령으로 볼지 정하는 데 쓰는 지금 상태. */
data class TalkState(
    /** 확인을 기다리는 일을 물어본 글. 없으면 null이다. */
    val pending: String?,
    val canUndo: Boolean,
)

const val MAX_ACTION_COMMANDS = 5

/** 되돌리기와 중복 확인에 쓰는 기록을 지우는 기간. */
val ACTION_RETENTION: Duration = Duration.ofHours(24)

/** 회원이 확인하기를 기다리는 시간. */
val ACTION_CONFIRM_WINDOW: Duration = Duration.ofMinutes(10)

private const val MAX_TARGETS = 50
private val DEFAULT_EVENT_LENGTH: Duration = Duration.ofHours(1)

private const val CALENDAR_BLOCKED = "캘린더 연동과 동의가 있어야 일정을 찾아 바꿀 수 있어요."
private const val DEVICE_BLOCKED = "휴대폰 캘린더에서 온 일정은 여기서 바꿔도 다음 동기화에 되돌아가요. 휴대폰 캘린더에서 바꿔 주세요."

/**
 * AI가 말에서 뽑은 명령을 회원 본인의 데이터에 실행하고, 확인받고, 되돌린다 (docs/spec/ai-action.md, ADR 0027).
 * 값의 검증과 저장은 각 도메인 서비스가 한다. 명령마다 트랜잭션이 따로라 하나가 실패해도 나머지는 남는다.
 */
@Service
class AiActionService(
    private val actionRepository: AiActionRepository,
    private val requestRepository: AiActionRequestRepository,
    private val calendarService: CalendarService,
    private val routineService: RoutineService,
    private val shoppingService: ShoppingService,
    private val validator: Validator,
    private val transactionTemplate: TransactionTemplate,
    private val properties: AiActionProperties,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * 명령을 순서대로 실행하고 결과를 돌려준다. 설정이 꺼져 있으면 아무것도 하지 않고 빈 목록이다.
     * 같은 [requestKey]가 다시 오면 실행하지 않고 처음 결과를 준다. 처리하다 멈춘 요청이면 남은 명령만 이어서 한다.
     * CONFIRM, CANCEL, UNDO 하나의 결과는 여러 개일 수 있다.
     */
    fun execute(
        memberId: Long,
        requestKey: String,
        commands: List<ActionCommand>,
    ): List<ActionResult> {
        if (!properties.enabled) return emptyList()
        if (commands.size > MAX_ACTION_COMMANDS) {
            throw ExpectedException("명령은 한 번에 ${MAX_ACTION_COMMANDS}개까지 보낼 수 있습니다.", HttpStatus.BAD_REQUEST)
        }
        val opened = locked(memberId) { findOrCreateRequest(memberId, requestKey, commands) }
        // AI가 같은 말을 다시 풀면 명령이 달라질 수 있다. 처음 것만 실행한다.
        if (opened.commandsHash != commands.hashCode()) return opened.results.flatten()
        val answersPending = commands.any { it.kind == ActionKind.CONFIRM.name || it.kind == ActionKind.CANCEL.name }
        return commands.flatMapIndexed { index, command ->
            val slot = CommandSlot(memberId, requestKey, index)
            timed(command.kind) {
                attempt(command.kind, { once(slot, !answersPending) { run(it, command) } }) { failed ->
                    once(slot, !answersPending) { listOf(failed) }
                }
            }
        }
    }

    fun isEnabled(): Boolean = properties.enabled

    /** [requestKey]로 이미 실행한 결과. 처음 보는 요청이면 null이다. */
    fun findResults(
        memberId: Long,
        requestKey: String,
    ): List<ActionResult>? =
        requestRepository
            .findByMemberIdAndRequestKey(memberId, requestKey)
            ?.results
            ?.flatten()
            ?.ifEmpty { null }

    /**
     * [askedIds]는 바로 앞 답변이 물어본 일이다. 10분 안이라도 그 뒤에 다른 이야기를 했으면 "응"이 그 일의 답이 아닐 수 있어 넣지 않는다.
     * 되돌리기는 채팅과 통화를 가리지 않고 회원이 가장 최근에 한 일을 본다. [undoLatest]와 같다.
     */
    fun findTalkState(
        memberId: Long,
        askedIds: Set<Long>,
    ): TalkState {
        val pending =
            actionRepository.findAllByMemberIdAndStateOrderById(memberId, AiActionState.PENDING).filter {
                it.id in askedIds &&
                    isAnswerable(it)
            }
        return TalkState(
            pending = pending.joinToString(" ", transform = ::ask).ifEmpty { null },
            canUndo = findLatest(memberId, now()).orEmpty().any { it.state == AiActionState.DONE },
        )
    }

    /**
     * 저장해 둔 결과를 지금 상태에 맞춘다. [ActionResult.actionId]는 지금 되돌리거나 확인할 수 있을 때만 남기고,
     * 물어본 일을 그 뒤에 했으면 한 일로 바꾼다. 본인 기록만 본다.
     */
    fun refresh(
        memberId: Long,
        results: List<List<ActionResult>>,
    ): List<List<ActionResult>> {
        val ids = results.flatten().mapNotNull { it.actionId }.toSet()
        if (ids.isEmpty()) return results
        val actions =
            if (properties.enabled) {
                actionRepository
                    .findAllByMemberIdAndIdIn(
                        memberId,
                        ids,
                    ).filter(::isKept)
                    .associateBy { it.id }
            } else {
                emptyMap()
            }
        return results.map { list -> list.map { refresh(it, actions[it.actionId]) } }
    }

    private fun refresh(
        result: ActionResult,
        action: AiAction?,
    ): ActionResult {
        val asked = result.status == ActionStatus.NEEDS_CONFIRM
        return when {
            asked && action?.state == AiActionState.DONE -> done(result.kind, action)
            asked && action != null && isAnswerable(action) -> result
            result.undoable && action?.state == AiActionState.DONE -> result
            else -> result.copy(actionId = null, undoable = false)
        }
    }

    fun undo(
        memberId: Long,
        actionId: Long,
    ): ActionResult = onAction(memberId, actionId, ActionKind.UNDO) { undo(it) }

    fun confirm(
        memberId: Long,
        actionId: Long,
    ): ActionResult = onAction(memberId, actionId, ActionKind.CONFIRM) { confirm(it, now()) }

    fun cancel(
        memberId: Long,
        actionId: Long,
    ): ActionResult = onAction(memberId, actionId, ActionKind.CANCEL) { cancel(it) }

    /** 24시간이 지난 기록과 10분이 지난 확인 대기를 지운다. 설정을 꺼도 남은 기록은 지운다. */
    fun deleteExpired() {
        requestRepository.deleteAllCreatedBefore(now() - ACTION_RETENTION)
        actionRepository.cancelPendingCreatedBefore(now() - ACTION_CONFIRM_WINDOW)
    }

    private data class CommandSlot(
        val memberId: Long,
        val requestKey: String,
        val index: Int,
    )

    private fun findOrCreateRequest(
        memberId: Long,
        requestKey: String,
        commands: List<ActionCommand>,
    ): AiActionRequest =
        requestRepository.findByMemberIdAndRequestKey(memberId, requestKey)
            ?: requestRepository.save(AiActionRequest(memberId, requestKey, commands.hashCode(), now()))

    /** 이 순서의 명령을 이미 끝냈으면 그 결과를 주고, 아니면 [block]의 변경과 결과를 한 트랜잭션으로 저장한다. */
    private fun once(
        slot: CommandSlot,
        dropPending: Boolean,
        block: (AiActionRequest) -> List<ActionResult>,
    ): List<ActionResult> =
        locked(slot.memberId) {
            val request = requireNotNull(requestRepository.findByMemberIdAndRequestKey(slot.memberId, slot.requestKey))
            request.results.getOrNull(slot.index) ?: run {
                if (dropPending) findPending(request).forEach { it.close(AiActionState.CANCELED) }
                block(request).also { request.results += listOf(it) }
            }
        }

    private fun onAction(
        memberId: Long,
        actionId: Long,
        kind: ActionKind,
        block: (AiAction) -> ActionResult,
    ): ActionResult =
        timed(kind.name) {
            attempt(
                kind.name,
                {
                    locked(memberId) { actionRepository.findByIdAndMemberId(actionId, memberId)?.takeIf(::isKept)?.let(block) }
                        .let(::listOfNotNull)
                },
            ) { failed -> listOf(failed.copy(actionId = actionId)) }
        }.firstOrNull() ?: throw ExpectedException("실행 기록을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)

    /** 예외가 나면 그 트랜잭션이 되돌아간 뒤 [onFailure]에 실패 결과를 넘긴다. */
    private fun attempt(
        kind: String,
        block: () -> List<ActionResult>,
        onFailure: (ActionResult) -> List<ActionResult>,
    ): List<ActionResult> =
        try {
            block()
        } catch (e: ActionStop) {
            onFailure(ActionResult(kind, e.status, e.message, candidates = e.candidates))
        } catch (e: ExpectedException) {
            onFailure(ActionResult(kind, e.status.toActionStatus(), e.message))
        } catch (e: Exception) {
            // DB 오류 메시지에는 제목이 들어 있을 수 있어 예외 종류만 적는다.
            log.warn("AI action failed error={}", e.javaClass.simpleName)
            onFailure(ActionResult(kind, ActionStatus.FAILED, "저장하지 못해서 하지 않았어요."))
        }

    private fun HttpStatus.toActionStatus(): ActionStatus =
        when (this) {
            HttpStatus.BAD_REQUEST -> ActionStatus.INVALID
            HttpStatus.NOT_FOUND -> ActionStatus.NOT_FOUND
            HttpStatus.FORBIDDEN, HttpStatus.CONFLICT -> ActionStatus.NOT_ALLOWED
            else -> ActionStatus.FAILED
        }

    private fun timed(
        kind: String,
        block: () -> List<ActionResult>,
    ): List<ActionResult> {
        val started = System.nanoTime()
        // 모르는 kind에는 AI가 만든 아무 글자나 들어 있을 수 있다.
        val name = ActionKind.entries.find { it.name == kind }?.name ?: "UNKNOWN"
        return block().onEach {
            log.info(
                "AI action kind={} status={} elapsedMs={}",
                name,
                it.status,
                (System.nanoTime() - started) / 1_000_000,
            )
        }
    }

    private fun <T> locked(
        memberId: Long,
        block: () -> T,
    ): T =
        transactionTemplate.execute {
            actionRepository.lockByMemberId(memberId)
            block()
        } as T

    // 밀리초로 잘라, 실행 시각을 저장한 뒤에도 그다음에 생긴 기록보다 늦어지지 않게 한다.
    private fun now(): Instant = clock.instant().truncatedTo(ChronoUnit.MILLIS)

    private fun isKept(action: AiAction): Boolean = action.createdAt > now() - ACTION_RETENTION

    private fun isAnswerable(action: AiAction): Boolean =
        action.state == AiActionState.PENDING && action.createdAt > now() - ACTION_CONFIRM_WINDOW

    private fun ask(action: AiAction): String {
        val detail = requireNotNull(action.detail)
        return text().ask(action.kind, detail.steps, ParsedCommand(detail.command))
    }

    /** [before]보다 먼저 온 요청 중 가장 최근 것이 한 일. 이미 되돌린 것도 들어 있다. 24시간이 지났거나 없으면 null이다. */
    private fun findLatest(
        memberId: Long,
        before: Instant,
    ): List<AiAction>? =
        actionRepository
            .findFirstByMemberIdAndExecutedAtLessThanOrderByExecutedAtDesc(memberId, before)
            ?.takeIf(::isKept)
            ?.let { actionRepository.findAllByMemberIdAndExecutedAtOrderByIdDesc(memberId, requireNotNull(it.executedAt)) }

    private fun run(
        request: AiActionRequest,
        command: ActionCommand,
    ): List<ActionResult> =
        when (val kind = ActionKind.entries.find { it.name == command.kind }) {
            null -> throw ActionStop(ActionStatus.INVALID, "할 수 없는 일이라 하지 않았어요.")
            ActionKind.CONFIRM ->
                findPending(request)
                    .ifEmpty { throw ActionStop(ActionStatus.NOT_FOUND, "확인을 기다리는 일이 없어요.") }
                    .map { confirm(it, request.createdAt) }
            ActionKind.CANCEL ->
                findPending(request)
                    .ifEmpty { throw ActionStop(ActionStatus.NOT_FOUND, "취소할 일이 없어요.") }
                    .map(::cancel)
            ActionKind.UNDO -> undoLatest(request)
            else -> listOf(start(request, kind, command))
        }

    /** 앞선 요청이 물어보고 아직 답을 듣지 못한 일. 같은 요청에 든 확인은 회원이 답한 것이 아니라서 이번 요청의 것은 뺀다. */
    private fun findPending(request: AiActionRequest): List<AiAction> =
        actionRepository.findAllByMemberIdAndStateOrderById(request.memberId, AiActionState.PENDING).filter { it.requestId != request.id }

    private fun start(
        request: AiActionRequest,
        asked: ActionKind,
        command: ActionCommand,
    ): ActionResult {
        val memberId = request.memberId
        val parsed = ParsedCommand(command)
        val kind = pickKind(memberId, asked, parsed)
        val action =
            AiAction(
                memberId = memberId,
                requestId = requireNotNull(request.id),
                kind = kind,
                state = AiActionState.PENDING,
                detail = null,
                createdAt = request.createdAt,
            )
        if (kind.name.startsWith("ADD_")) {
            action.complete(ActionDetail(command, listOf(add(memberId, kind, parsed))), request.createdAt)
            return done(kind.name, actionRepository.save(action))
        }
        val targets = find(memberId, kind, parsed)
        val changes = targets.map { change(memberId, kind, parsed, it) }
        if (kind.isDelete() || targets.size > 1) {
            val detail = ActionDetail(command, targets.map { ActionStep(before = it) })
            action.detail = detail
            val id = actionRepository.save(action).id
            return ActionResult(kind.name, ActionStatus.NEEDS_CONFIRM, text().ask(kind, detail.steps, parsed), actionId = id)
        }
        action.complete(ActionDetail(command, targets.zip(changes) { before, run -> ActionStep(before, run()) }), request.createdAt)
        return done(kind.name, actionRepository.save(action))
    }

    private fun done(
        kind: String,
        action: AiAction,
    ): ActionResult {
        val steps = requireNotNull(action.detail).steps
        return ActionResult(kind, ActionStatus.DONE, text().done(action.kind, steps), actionId = action.id, undoable = true)
    }

    private fun refused(
        kind: ActionKind,
        text: String,
        status: ActionStatus = ActionStatus.NOT_ALLOWED,
    ) = ActionResult(kind.name, status, text)

    private fun confirm(
        action: AiAction,
        executedAt: Instant,
    ): ActionResult {
        val kind = ActionKind.CONFIRM
        // 앱이 응답을 받지 못해 다시 보낼 수 있다.
        if (action.state == AiActionState.DONE) return done(kind.name, action)
        if (action.state != AiActionState.PENDING) return refused(kind, "이미 취소한 일이라 하지 않았어요.")
        if (action.createdAt <= now() - ACTION_CONFIRM_WINDOW) {
            action.close(AiActionState.CANCELED)
            return refused(kind, "확인할 시간이 지나서 하지 않았어요.", ActionStatus.NOT_FOUND)
        }
        val detail = requireNotNull(action.detail)
        val targets = detail.steps.mapNotNull { it.before }
        if (isCalendarBlocked(action.memberId, targets)) return refused(kind, CALENDAR_BLOCKED)
        if (targets.any { !isUnchanged(action.memberId, it) }) {
            action.close(AiActionState.CANCELED)
            return refused(kind, "물어본 뒤에 ${text().names(targets)} ${action.kind.target?.label}이 바뀌었거나 없어져서 하지 않았어요.")
        }
        val command = ParsedCommand(detail.command)
        val changes = targets.map { change(action.memberId, action.kind, command, it) }
        action.complete(detail.copy(steps = targets.zip(changes) { before, run -> ActionStep(before, run()) }), executedAt)
        return done(kind.name, action)
    }

    private fun cancel(action: AiAction): ActionResult {
        val kind = ActionKind.CANCEL
        val steps = action.detail?.steps
        return when (action.state) {
            AiActionState.PENDING -> {
                action.close(AiActionState.CANCELED)
                ActionResult(kind.name, ActionStatus.DONE, text().canceled(action.kind, steps.orEmpty()), actionId = action.id)
            }
            AiActionState.CANCELED -> ActionResult(kind.name, ActionStatus.DONE, "이미 하지 않기로 한 일이에요.", actionId = action.id)
            else -> refused(kind, "이미 한 일이라 취소할 수 없어요.")
        }
    }

    private fun undoLatest(request: AiActionRequest): List<ActionResult> =
        (findLatest(request.memberId, request.createdAt) ?: throw ActionStop(ActionStatus.NOT_FOUND, "되돌릴 일이 없어요."))
            .filter { it.state == AiActionState.DONE }
            .ifEmpty { throw ActionStop(ActionStatus.NOT_ALLOWED, "이미 되돌린 일이에요.") }
            .map(::undo)

    private fun undo(action: AiAction): ActionResult {
        val kind = ActionKind.UNDO
        if (action.state == AiActionState.UNDONE) return refused(kind, "이미 되돌린 일이에요.")
        if (action.state != AiActionState.DONE) return refused(kind, "하지 않은 일이라 되돌릴 수 없어요.")
        val steps = requireNotNull(action.detail).steps
        if (isCalendarBlocked(action.memberId, steps.mapNotNull { it.before })) return refused(kind, CALENDAR_BLOCKED)
        val results = steps.mapNotNull { it.after }
        if (results.any { !isUnchanged(action.memberId, it) }) {
            return refused(kind, "그 뒤에 ${text().names(results)} ${action.kind.target?.label}이 바뀌었거나 없어져서 되돌리지 않았어요.")
        }
        steps.asReversed().forEach { revert(action, it) }
        val text = text().undone(action.kind, steps)
        action.close(AiActionState.UNDONE)
        return ActionResult(kind.name, ActionStatus.DONE, text, actionId = action.id)
    }

    /** 이미 있던 일정을 다루는 일은 연동과 동의가 있을 때만 한다. */
    private fun isCalendarBlocked(
        memberId: Long,
        before: List<ActionTarget>,
    ): Boolean = before.any { it.event != null } && !calendarService.isIntegrated(memberId)

    private fun isUnchanged(
        memberId: Long,
        target: ActionTarget,
    ): Boolean = target == findCurrent(memberId, target)

    private fun findCurrent(
        memberId: Long,
        target: ActionTarget,
    ): ActionTarget? =
        when {
            target.event != null -> calendarService.findEvent(memberId, target.event.id)?.toTarget()
            target.task != null -> routineService.findRoutine(memberId, target.task.id)?.toTarget()
            target.shopping != null -> shoppingService.listItems(memberId).find { it.id == target.shopping.id }?.toTarget()
            else -> shoppingService.listOwnedItems(memberId).find { it.id == target.pantry?.id }?.toTarget()
        }

    private fun text() = ActionText(now().toKstDate())

    /** 요청 DTO의 제약을 컨트롤러와 똑같이 확인한다. */
    private fun <T : Any> valid(reqDto: T): T {
        validator.validate(reqDto).firstOrNull()?.let { throw ActionStop(ActionStatus.INVALID, it.message) }
        return reqDto
    }

    private fun add(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
    ): ActionStep {
        val title = command.title ?: throw ActionStop(ActionStatus.INVALID, "이름을 알려 주세요.")
        return when (kind) {
            ActionKind.ADD_EVENT -> {
                val date = command.date ?: throw ActionStop(ActionStatus.INVALID, "날짜를 알려 주세요.")
                val time = command.time ?: throw ActionStop(ActionStatus.INVALID, "시각을 알려 주세요.")
                val startAt = instantAt(date, time)
                val endAt = command.endTime?.let { instantAt(date, it) } ?: (startAt + DEFAULT_EVENT_LENGTH)
                ActionStep(after = calendarService.addEvent(memberId, valid(CreateCalendarEventReqDto(title, startAt, endAt))).toTarget())
            }
            ActionKind.ADD_TASK -> ActionStep(after = addTask(memberId, title, command).toTarget())
            ActionKind.ADD_SHOPPING -> {
                val reqDto = valid(CreateShoppingItemReqDto(name = title, quantity = command.quantity))
                ActionStep(after = shoppingService.addItem(memberId, reqDto).toTarget())
            }
            else -> {
                // 같은 이름이 있으면 서비스가 그 물건을 고친다. 되돌릴 때 지우지 않게 전의 값을 남긴다.
                val before = shoppingService.listOwnedItems(memberId)
                val added = shoppingService.addOwnedItem(memberId, valid(CreateOwnedItemReqDto(name = title, quantity = command.quantity)))
                ActionStep(before = before.find { it.id == added.id }?.toTarget(), after = added.toTarget())
            }
        }
    }

    private fun addTask(
        memberId: Long,
        title: String,
        command: ParsedCommand,
    ): RoutineResDto {
        val date = command.date
        val today = now().toKstDate()
        if (date != null && date < today) throw ActionStop(ActionStatus.INVALID, "지난 날짜로는 할 일을 추가할 수 없어요.")
        val once = CreateRoutineReqDto(name = title, category = RoutineCategory.OTHER, dueOn = date ?: today)
        val repeatDays = command.repeatDays ?: return routineService.createRoutine(memberId, valid(once))
        if (repeatDays < 1) throw ActionStop(ActionStatus.INVALID, "며칠마다 반복할지는 1일 이상이어야 해요.")
        val routine = routineService.createRoutine(memberId, valid(once.copy(initialCycleDays = repeatDays, dueOn = null)))
        val due = routine.nextDueAt?.toKstDate()
        if (date == null || due == null || date == due) return routine
        // 음수면 뒤로 옮긴다. 미루기로 옮기면 회원이 미루지 않은 기록이 남는다.
        return routineService.advanceRoutine(memberId, routine.id, ChronoUnit.DAYS.between(date, due).toInt())
    }

    /**
     * AI는 회원의 목록을 몰라 "모임 미뤄 줘"의 모임이 일정인지 할 일인지 자주 틀린다. 실제로 있는 쪽의 종류를 고른다.
     * 할 일은 날짜만 바꿀 수 있어, 시각이나 새 이름을 말했으면 일정이다. 캘린더 동의가 없으면 일정은 없는 것으로 본다.
     */
    private fun pickKind(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
    ): ActionKind {
        val title = command.title
        if (title == null || (kind != ActionKind.UPDATE_EVENT && kind != ActionKind.POSTPONE_TASK)) return kind
        val onlyDate = listOf(command.time, command.newTime, command.endTime, command.newTitle).all { it == null }
        if (kind == ActionKind.UPDATE_EVENT && (!onlyDate || command.newDate == null)) return kind
        val events = matchByTitle(title, findEvents(memberId, command).orEmpty()) { it.name() }
        val tasks = matchByTitle(title, findTasks(memberId)) { it.name() }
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
                throw ActionStop(ActionStatus.AMBIGUOUS, text, text().candidates(dueTasks + events))
            }
        }
    }

    private fun find(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
    ): List<ActionTarget> {
        val type = requireNotNull(kind.target)
        val label = type.label
        val title = command.title
        if (title == null && !command.all && !(type == ActionTargetType.EVENT && command.date != null)) {
            throw ActionStop(ActionStatus.INVALID, "어떤 ${label}인지 이름을 알려 주세요.")
        }
        val pool =
            when (type) {
                ActionTargetType.EVENT ->
                    findEvents(memberId, command) ?: throw ActionStop(ActionStatus.NOT_ALLOWED, CALENDAR_BLOCKED)
                ActionTargetType.TASK -> findTasks(memberId)
                ActionTargetType.SHOPPING -> shoppingService.listItems(memberId).filterNot { it.checked }.map { it.toTarget() }
                ActionTargetType.PANTRY -> shoppingService.listOwnedItems(memberId).map { it.toTarget() }
            }
        val named = if (title == null) pool else matchByTitle(title, pool) { it.name() }
        val found = if (type == ActionTargetType.TASK) narrowTasks(kind, command, named) else named
        val asked = title?.let { "'$it' " }.orEmpty()
        if (found.isEmpty()) throw ActionStop(ActionStatus.NOT_FOUND, "$asked${label}을 찾지 못했어요.")
        if (found.size > 1 && !command.all) {
            val text = "$asked${label}이 ${found.size}개 있어요. 어느 것인지 알려 주세요."
            throw ActionStop(ActionStatus.AMBIGUOUS, text, text().candidates(found))
        }
        if (found.any { it.event?.externalId != null }) throw ActionStop(ActionStatus.NOT_ALLOWED, DEVICE_BLOCKED)
        if (found.size > MAX_TARGETS) throw ActionStop(ActionStatus.NOT_ALLOWED, "한 번에 ${MAX_TARGETS}개까지만 바꿀 수 있어요.")
        return found
    }

    private fun findTasks(memberId: Long): List<ActionTarget> = routineService.listRoutines(memberId).map { it.toTarget() }

    private fun ActionTarget.due(): LocalDate? = task?.nextDueAt?.toKstDate()

    /** 말한 날, 말하지 않았으면 오늘부터 1년 안에 시작하는 일정. 캘린더 연동이나 동의가 없으면 null이다. */
    private fun findEvents(
        memberId: Long,
        command: ParsedCommand,
    ): List<ActionTarget>? {
        val from = command.date ?: now().toKstDate()
        val to = command.date?.plusDays(1) ?: from.plusYears(1)
        return calendarService
            .findEvents(memberId, instantAt(from, LocalTime.MIDNIGHT), instantAt(to, LocalTime.MIDNIGHT))
            ?.filter { command.time == null || (!it.allDay && it.startAt.toKstTime() == command.time) }
            ?.map { it.toTarget() }
    }

    /**
     * 할 일의 날짜는 예정일이다. 반복하는 일이라 "오늘 빨래했어"의 오늘이 예정일과 다를 수 있어, 이름이 맞는 것이 여럿일 때만 좁히는 데 쓴다.
     * 이름 없이 모두라고 하면 그날(말하지 않았으면 오늘)까지인 것만 고르고, 지울 때 날짜가 없으면 전부다.
     */
    private fun narrowTasks(
        kind: ActionKind,
        command: ParsedCommand,
        named: List<ActionTarget>,
    ): List<ActionTarget> {
        if (command.title == null) {
            val until = command.date ?: now().toKstDate().takeIf { !kind.isDelete() } ?: return named
            return named.filter { target -> target.due()?.let { it <= until } == true }
        }
        if (named.size < 2 || command.all || command.date == null) return named
        return named.filter { it.due() == command.date }.ifEmpty { named }
    }

    /** 대상 하나를 바꿀 준비를 한다. 값이 틀렸으면 여기서 멈추고, 돌려준 함수를 불러야 저장한다. 지우면 그 함수가 null을 돌려준다. */
    private fun change(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
        target: ActionTarget,
    ): () -> ActionTarget? {
        val event = target.event
        val task = target.task
        val shopping = target.shopping
        return when {
            kind == ActionKind.UPDATE_EVENT && event != null -> {
                val reqDto = toUpdate(event, command)
                ({ calendarService.updateEvent(memberId, event.id, reqDto).toTarget() })
            }
            kind == ActionKind.COMPLETE_TASK && task != null -> ({ routineService.completeRoutine(memberId, task.id, now()).toTarget() })
            kind == ActionKind.POSTPONE_TASK && task != null -> {
                val days = postponeDays(task, command)
                ({ routineService.postponeRoutine(memberId, task.id, days).toTarget() })
            }
            kind == ActionKind.CHECK_SHOPPING && shopping != null -> (
                {
                    shoppingService
                        .setChecked(
                            memberId,
                            shopping.id,
                            true,
                        ).toTarget()
                }
            )
            else -> {
                check(kind.isDelete()) { "Unexpected kind $kind" }
                (
                    {
                        delete(memberId, target)
                        null
                    }
                )
            }
        }
    }

    private fun delete(
        memberId: Long,
        target: ActionTarget,
    ) = when {
        target.event != null -> calendarService.deleteEvent(memberId, target.event.id)
        target.task != null -> routineService.deleteRoutine(memberId, target.task.id)
        target.shopping != null -> shoppingService.deleteItem(memberId, target.shopping.id)
        else -> shoppingService.deleteOwnedItem(memberId, requireNotNull(target.pantry).id)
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
        return valid(
            UpdateCalendarEventReqDto(
                title = command.newTitle ?: event.title,
                startAt = startAt,
                endAt = command.endTime?.let { instantAt(date, it) } ?: (startAt + length),
                allDay = allDay,
                location = event.location,
            ),
        )
    }

    private fun postponeDays(
        task: RoutineResDto,
        command: ParsedCommand,
    ): Int {
        val newDate = command.newDate ?: throw ActionStop(ActionStatus.INVALID, "언제로 미룰지 날짜를 알려 주세요.")
        val today = now().toKstDate()
        // 이미 밀린 할 일은 서비스가 지금부터 센다.
        val from = maxOf(task.nextDueAt?.toKstDate() ?: today, today)
        if (newDate <= from) throw ActionStop(ActionStatus.INVALID, "'${task.name}' 할 일은 ${text().date(from)} 뒤로만 미룰 수 있어요.")
        return valid(PostponeRoutineReqDto(ChronoUnit.DAYS.between(from, newDate).toInt())).days
    }

    private fun revert(
        action: AiAction,
        step: ActionStep,
    ) {
        val memberId = action.memberId
        val (before, after) = step
        when {
            before == null -> delete(memberId, requireNotNull(after))
            before.event != null -> restoreEvent(memberId, before.event, after?.event)
            before.task != null ->
                if (after?.task == null) {
                    routineService.restoreRoutine(memberId, before.task)
                } else {
                    routineService.restoreSchedule(memberId, after.task.id, before.task, requireNotNull(action.executedAt))
                }
            before.shopping != null ->
                if (after?.shopping == null) {
                    shoppingService.restoreItem(memberId, before.shopping)
                } else {
                    shoppingService.setChecked(memberId, after.shopping.id, before.shopping.checked)
                }
            else -> shoppingService.restoreOwnedItem(memberId, requireNotNull(before.pantry))
        }
    }

    private fun restoreEvent(
        memberId: Long,
        before: CalendarEventResDto,
        after: CalendarEventResDto?,
    ) {
        if (after == null) {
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

    private fun instantAt(
        date: LocalDate,
        time: LocalTime,
    ): Instant = date.atTime(time).atZone(KST).toInstant()
}
