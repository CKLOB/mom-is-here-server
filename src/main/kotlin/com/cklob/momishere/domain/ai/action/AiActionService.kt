package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.context.toKstDate
import com.cklob.momishere.domain.knowhow.guide.GuideResDto
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** 말로 시킨 일 설정. [token]은 AI 서비스가 통화 중에 server를 부를 때 쓰는 비밀값이고, 비어 있으면 그 경로를 항상 거절한다. */
@ConfigurationProperties(prefix = "ai.actions")
data class AiActionProperties(
    val enabled: Boolean = false,
    val token: String = "",
    /** 폰이 실행하는 명령(#290)을 쓸지. [enabled]도 켜야 한다. */
    val device: Boolean = false,
) {
    /** 통화에서도 쓸 수 있는지. 비밀값이 없으면 통화에서 온 요청을 모두 거절하므로 켜지 않은 것과 같다. */
    val usableInCalls: Boolean get() = enabled && token.isNotBlank()

    val deviceUsable: Boolean get() = enabled && device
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

/** AI 서비스가 확인할 글을 읽는 길이. 넘으면 회원이 듣지 못한 내용을 확인하게 되고 결과를 보내는 요청도 거절된다. */
private const val MAX_CONFIRM_LENGTH = 2000

/** 가족의 질문을 다시 적을 수 없을 때 대신 쓰는 물음. */
private const val ASK_ANSWER = "받은 질문에 답을 보낼까요?"

/** 말한 본문을 여러 글에 똑같이 덮어쓰지 않게 하나만 고친다. 하나만 찾을 수 있는 저장도 이름을 말해야 한다. */
private val ONE_AT_A_TIME =
    setOf(
        ActionKind.UPDATE_TIP,
        ActionKind.UPDATE_FAMILY_RECIPE,
        ActionKind.SAVE_TIP,
        ActionKind.UPDATE_TASK,
        ActionKind.UPDATE_SHOPPING,
        ActionKind.UPDATE_PANTRY,
        ActionKind.UPDATE_BILL,
        ActionKind.ANSWER_PARENT,
        ActionKind.UPDATE_POST,
    )

/**
 * AI가 말에서 뽑은 명령을 회원 본인의 데이터에 실행하고, 확인받고, 되돌린다 (docs/spec/ai-action.md, ADR 0027).
 * 대상마다 다른 부분은 [ActionHandler]가 한다. 명령마다 트랜잭션이 따로라 하나가 실패해도 나머지는 남는다.
 */
@Service
class AiActionService(
    private val actionRepository: AiActionRepository,
    private val requestRepository: AiActionRequestRepository,
    handlers: List<ActionHandler>,
    private val eventOrTaskPicker: EventOrTaskPicker,
    private val transactionTemplate: TransactionTemplate,
    private val properties: AiActionProperties,
    phoneCall: PhoneCallProperties = PhoneCallProperties(),
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val handlers = handlers.associateBy { it.type }
    private val devices = DeviceActions(actionRepository, properties, phoneCall, clock)

    /**
     * 명령을 순서대로 실행하고 결과를 돌려준다. 설정이 꺼져 있으면 아무것도 하지 않고 빈 목록이다.
     * 같은 [requestKey]가 다시 오면 실행하지 않고 처음 결과를 준다. 처리하다 멈춘 요청이면 남은 명령만 이어서 한다.
     * CONFIRM, CANCEL, UNDO 하나의 결과는 여러 개일 수 있다.
     * [capabilities]는 이 말을 보낸 앱이 할 수 있는 일이다. 폰 명령의 결과는 다시 온 요청에도 지금 상태로 준다.
     */
    fun execute(
        memberId: Long,
        requestKey: String,
        commands: List<ActionCommand>,
        capabilities: Set<DeviceCapability>? = null,
    ): List<ActionResult> {
        if (!properties.enabled) return emptyList()
        if (commands.size > MAX_ACTION_COMMANDS) {
            throw ExpectedException("명령은 한 번에 ${MAX_ACTION_COMMANDS}개까지 보낼 수 있습니다.", HttpStatus.BAD_REQUEST)
        }
        val opened = locked(memberId) { findOrCreateRequest(memberId, requestKey, commands) }
        // AI가 같은 말을 다시 풀면 명령이 달라질 수 있다. 처음 것만 실행한다.
        if (opened.commandsHash != commands.hashCode()) return withDevice(memberId, withoutRevoked(memberId, opened.results.flatten()))
        val answersPending = commands.any { it.kind == ActionKind.CONFIRM.name || it.kind == ActionKind.CANCEL.name }
        val results =
            commands.flatMapIndexed { index, command ->
                val slot = CommandSlot(memberId, requestKey, index)
                timed(command.kind) {
                    attempt(command.kind, { once(slot, !answersPending) { run(it, command, capabilities) } }) { failed ->
                        once(slot, !answersPending) { listOf(failed) }
                    }
                }
            }
        return withDevice(memberId, results)
    }

    fun isEnabled(): Boolean = properties.enabled

    fun isDeviceEnabled(): Boolean = properties.deviceUsable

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
            ?.let { withDevice(memberId, withoutRevoked(memberId, it)) }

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
            pending = pending.joinToString(" ") { if (isRevoked(it)) ASK_ANSWER else ask(it) }.ifEmpty { null },
            canUndo = findLatest(memberId, now()).orEmpty().any { it.state == AiActionState.DONE && it.kind.undoable },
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
            action?.isGiven() == true -> devices.result(action, result.kind)
            result.status == ActionStatus.WAITING_DEVICE && action?.state == AiActionState.UNDONE ->
                ActionResult(result.kind, ActionStatus.DONE, "알람을 맞췄다가 되돌렸어요.")
            // 기록을 지운 뒤라 폰이 했는지 모른다.
            result.status == ActionStatus.WAITING_DEVICE ->
                result.copy(text = "${result.text} 결과는 이제 볼 수 없어요.", actionId = null, device = null)
            asked && action != null && isAnswerable(action) -> result
            (asked || result.undoable) && action?.state == AiActionState.DONE ->
                done(result.kind, action).let { if (it.undoable) it else it.copy(actionId = null) }
            // 바로 하는 일이라 취소됐으면 뒤에서 만들다 실패한 것이다.
            action?.kind == ActionKind.ADD_GUIDE && action.state == AiActionState.CANCELED ->
                ActionResult(result.kind, ActionStatus.FAILED, "생활 가이드를 만들지 못했어요. 다시 말해 주세요.")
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
            request.results.getOrNull(slot.index)?.let { withoutRevoked(slot.memberId, it) } ?: run {
                if (dropPending) findPending(request).forEach { it.close(AiActionState.CANCELED) }
                // 폰이 할 일에는 문자 내용이 있고 곧 만료된다. 돌려줄 때마다 기록에서 다시 붙인다.
                block(request).also { results -> request.results += listOf(results.map { it.copy(device = null) }) }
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

    private fun now(): Instant = clock.nowMillis()

    private fun handlerOf(kind: ActionKind): ActionHandler = handlers.getValue(requireNotNull(kind.target))

    private fun isKept(action: AiAction): Boolean = action.createdAt > now() - ACTION_RETENTION

    private fun isAnswerable(action: AiAction): Boolean =
        action.state == AiActionState.PENDING && action.createdAt > now() - ACTION_CONFIRM_WINDOW

    private fun ask(action: AiAction): String = text().ask(action.kind, requireNotNull(action.detail))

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
        capabilities: Set<DeviceCapability>?,
    ): List<ActionResult> =
        when (val kind = ActionKind.entries.find { it.name == command.kind && it != ActionKind.COMPLETE_EVENT }) {
            null -> throw ActionStop(ActionStatus.INVALID, "할 수 없는 일이라 하지 않았어요.")
            ActionKind.CONFIRM ->
                findPending(request)
                    .ifEmpty { throw ActionStop(ActionStatus.NOT_FOUND, "확인을 기다리는 일이 없어요.") }
                    .map { devices.blocked(kind, it.kind, capabilities) ?: confirm(it, request.createdAt) }
            ActionKind.CANCEL ->
                findPending(request)
                    .ifEmpty { throw ActionStop(ActionStatus.NOT_FOUND, "취소할 일이 없어요.") }
                    .map(::cancel)
            ActionKind.UNDO -> undoLatest(request, capabilities)
            else ->
                listOf(
                    when (kind.capability) {
                        null -> start(request, kind, command)
                        else -> devices.blocked(kind, kind, capabilities) ?: devices.start(request, kind, command)
                    },
                )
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
        val kind = eventOrTaskPicker.pick(memberId, asked, parsed)
        val handler = handlerOf(kind)
        // AI와 앱은 COMPLETE_EVENT를 모른다.
        val toldKind = if (kind == ActionKind.COMPLETE_EVENT) asked.name else kind.name
        val action =
            AiAction(
                memberId = memberId,
                requestId = requireNotNull(request.id),
                kind = kind,
                state = AiActionState.PENDING,
                detail = null,
                createdAt = request.createdAt,
            )
        val targets = if (kind.isAdd()) listOf(null) else find(memberId, kind, parsed)
        val audience = handler.audience(memberId, kind, parsed, targets.first())
        val changes = targets.map { handler.prepare(memberId, kind, parsed, it) }
        val detail = ActionDetail(command, targets.map { ActionStep(before = it) }, audience?.text, audience?.memberIds.orEmpty())
        if (kind.isDelete() || targets.size > 1 || audience != null) {
            val text = text().ask(kind, detail)
            if (text.length > MAX_CONFIRM_LENGTH) {
                throw ActionStop(ActionStatus.INVALID, "글이 너무 길어서 말로는 보내거나 올릴 수 없어요. 앱에서 직접 써 주세요.")
            }
            action.detail = detail
            val id = actionRepository.save(action).id
            return ActionResult(toldKind, ActionStatus.NEEDS_CONFIRM, text, actionId = id)
        }
        action.complete(detail.copy(steps = changes.map { it() }), request.createdAt)
        return done(toldKind, actionRepository.save(action))
    }

    private fun done(
        kind: String,
        action: AiAction,
    ): ActionResult {
        val text = text().done(action.kind, requireNotNull(action.detail))
        return ActionResult(kind, ActionStatus.DONE, text, actionId = action.id, undoable = action.kind.undoable)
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
        if (action.isGiven()) return devices.result(action, kind.name)
        // 앱이 응답을 받지 못해 다시 보낼 수 있다.
        if (action.state == AiActionState.DONE) return done(kind.name, action)
        if (action.state != AiActionState.PENDING) return refused(kind, "이미 취소한 일이라 하지 않았어요.")
        if (action.createdAt <= now() - ACTION_CONFIRM_WINDOW) {
            action.close(AiActionState.CANCELED)
            return refused(kind, "확인할 시간이 지나서 하지 않았어요.", ActionStatus.NOT_FOUND)
        }
        if (action.kind.capability != null) return devices.confirm(action, executedAt)
        val handler = handlerOf(action.kind)
        val detail = requireNotNull(action.detail)
        val before = detail.steps.map { it.before }
        val targets = before.filterNotNull()
        blockedReason(action, targets)?.let { return refused(kind, it) }
        val command = ParsedCommand(detail.command)
        if (detail.audience != null && !hasSameAudience(action.memberId, handler, action.kind, command, detail)) {
            action.close(AiActionState.CANCELED)
            return refused(kind, "물어본 뒤에 볼 수 있는 사람이 바뀌어서 하지 않았어요. 다시 말해 주세요.")
        }
        if (targets.any { it != handler.findCurrent(action.memberId, it) }) {
            action.close(AiActionState.CANCELED)
            return refused(kind, "물어본 뒤에 ${changed(action, targets)} 바뀌었거나 없어져서 하지 않았어요.")
        }
        val changes = before.map { handler.prepare(action.memberId, action.kind, command, it) }
        action.complete(detail.copy(steps = changes.map { it() }), executedAt)
        return done(kind.name, action)
    }

    /** 물어본 글에 든 가족의 질문을 이제 AI에 보낼 수 없는지. 동의를 철회했거나 연결을 끊었을 때다 (ADR 0028). */
    private fun isRevoked(action: AiAction): Boolean {
        if (action.kind != ActionKind.ANSWER_PARENT) return false
        val detail = action.detail ?: return true
        return !hasSameAudience(action.memberId, handlerOf(action.kind), action.kind, ParsedCommand(detail.command), detail)
    }

    /** 저장해 둔 결과를 다시 줄 때 쓴다. 후보로 준 질문은 누구의 것인지 남기지 않아 늘 뺀다. */
    private fun withoutRevoked(
        memberId: Long,
        results: List<ActionResult>,
    ): List<ActionResult> =
        results.map { result ->
            val asked =
                result.actionId.takeIf {
                    result.kind == ActionKind.ANSWER_PARENT.name && result.status == ActionStatus.NEEDS_CONFIRM
                }
            when {
                result.kind == ActionKind.ANSWER_PARENT.name && result.candidates.isNotEmpty() -> result.copy(candidates = emptyList())
                asked != null &&
                    actionRepository
                        .findByIdAndMemberId(
                            asked,
                            memberId,
                        )?.let(::isRevoked) != false -> result.copy(text = ASK_ANSWER)
                else -> result
            }
        }

    private fun hasSameAudience(
        memberId: Long,
        handler: ActionHandler,
        kind: ActionKind,
        command: ParsedCommand,
        asked: ActionDetail,
    ): Boolean =
        try {
            handler.audience(memberId, kind, command, asked.steps.first().before) ==
                ActionAudience(asked.audience.orEmpty(), asked.audienceIds)
        } catch (e: ActionStop) {
            false
        }

    private fun cancel(action: AiAction): ActionResult {
        val kind = ActionKind.CANCEL
        val detail = action.detail
        if (action.isGiven()) return refused(kind, "이미 폰에 맡긴 일이라 여기서는 취소할 수 없어요. 폰에서 확인해 주세요.")
        return when (action.state) {
            AiActionState.PENDING -> {
                action.close(AiActionState.CANCELED)
                ActionResult(kind.name, ActionStatus.DONE, text().canceled(action.kind, requireNotNull(detail)), actionId = action.id)
            }
            AiActionState.CANCELED -> ActionResult(kind.name, ActionStatus.DONE, "이미 하지 않기로 한 일이에요.", actionId = action.id)
            else -> refused(kind, "이미 한 일이라 취소할 수 없어요.")
        }
    }

    private fun undoLatest(
        request: AiActionRequest,
        capabilities: Set<DeviceCapability>?,
    ): List<ActionResult> {
        val latest = findLatest(request.memberId, request.createdAt)
        // "방금 거"가 폰이 하고 있는 일이면 그 앞에 한 일을 대신 되돌리지 않는다.
        devices.requireNoneWaiting(request, latest?.first()?.executedAt)
        return (latest ?: throw ActionStop(ActionStatus.NOT_FOUND, "되돌릴 일이 없어요."))
            .filter { it.state == AiActionState.DONE }
            .ifEmpty { throw ActionStop(ActionStatus.NOT_ALLOWED, "이미 되돌린 일이에요.") }
            .map { devices.blocked(ActionKind.UNDO, it.kind, capabilities) ?: undo(it) }
    }

    private fun undo(action: AiAction): ActionResult {
        val kind = ActionKind.UNDO
        if (action.state == AiActionState.UNDONE) return refused(kind, "이미 되돌린 일이에요.")
        if (action.isGiven()) return devices.undo(action)
        if (action.state != AiActionState.DONE) return refused(kind, "하지 않은 일이라 되돌릴 수 없어요.")
        val handler = handlerOf(action.kind)
        val detail = requireNotNull(action.detail)
        if (!action.kind.undoable) return refused(kind, text().notUndoable(action.kind, detail))
        val steps = detail.steps
        blockedReason(action, steps.mapNotNull { it.before })?.let { return refused(kind, it) }
        val results = steps.mapNotNull { it.after }
        if (results.any { it != handler.findCurrent(action.memberId, it) }) {
            return refused(kind, "그 뒤에 ${changed(action, results)} 바뀌었거나 없어져서 되돌리지 않았어요.")
        }
        steps.asReversed().forEach { handler.revert(action.memberId, it, requireNotNull(action.executedAt)) }
        val text = text().undone(action.kind, detail)
        action.close(AiActionState.UNDONE)
        return ActionResult(kind.name, ActionStatus.DONE, text, actionId = action.id)
    }

    /**
     * 폰이 알린 결과를 기록한다. 처음 알린 것만 남고, 다시 알리면 그 결과를 준다.
     * 폰은 시간이 지나면 시작하지 않으므로 늦게 온 성공도 제때 한 일로 보고 받는다.
     */
    fun reportDevice(
        memberId: Long,
        actionId: Long,
        reqDto: DeviceResultReqDto,
    ): ActionResult = locked(memberId) { devices.report(findGiven(memberId, actionId), reqDto) }

    /** AI가 거는 전화를 바꾼다. 이미 끝났거나 탈퇴해 기록이 없으면 null이다. */
    fun updatePhoneCall(
        memberId: Long,
        actionId: Long,
        change: (PhoneCall) -> PhoneCall,
    ): ActionResult? =
        locked<ActionResult?>(memberId) {
            actionRepository
                .findByIdAndMemberId(actionId, memberId)
                ?.takeIf { it.state == AiActionState.CALLING }
                ?.let { devices.updateCall(it, change) }
        }

    /** 폰에 준 일의 지금 결과. */
    fun findDeviceResult(
        memberId: Long,
        actionId: Long,
    ): ActionResult = devices.result(findGiven(memberId, actionId))

    /** 깨우는 말을 만들 알람인지 확인한다. 폰에 준 본인의 알람이고 아직 울리지 않았어야 한다. 아니면 이유를 가리지 않고 404다. */
    fun requireAlarm(
        memberId: Long,
        actionId: Long,
    ) {
        val action = actionRepository.findByIdAndMemberId(actionId, memberId)
        if (!properties.deviceUsable || action == null || !isKept(action) || !devices.isUpcomingAlarm(action)) {
            throw ExpectedException("맞춘 알람을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
        }
    }

    private fun findGiven(
        memberId: Long,
        actionId: Long,
    ): AiAction =
        actionRepository.findByIdAndMemberId(actionId, memberId)?.takeIf { isKept(it) && it.isGiven() }
            ?: throw ExpectedException("폰에 맡긴 일을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)

    /** 저장한 결과에는 폰이 할 일이 없다. 폰에 맡긴 결과를 지금 상태로 바꾼다. */
    private fun withDevice(
        memberId: Long,
        results: List<ActionResult>,
    ): List<ActionResult> {
        val current = refresh(memberId, listOf(results.filter { it.status == ActionStatus.WAITING_DEVICE })).single().iterator()
        return results.map { if (it.status == ActionStatus.WAITING_DEVICE) current.next() else it }
    }

    /**
     * 뒤에서 만들던 생활 가이드를 끝낸다. 만들지 못했으면 [guide]가 null이다.
     * 그사이 되돌렸거나 탈퇴해 기록이 없으면 false를 돌려준다. 그때는 부른 쪽이 만든 가이드를 버린다.
     */
    fun finishGuide(
        memberId: Long,
        actionId: Long,
        guide: GuideResDto?,
    ): Boolean =
        locked(memberId) {
            val action = actionRepository.findByIdAndMemberId(actionId, memberId)
            val detail = action?.detail
            when {
                detail == null || action.state != AiActionState.DONE -> false
                else -> {
                    if (guide == null) {
                        action.close(AiActionState.CANCELED)
                    } else {
                        action.detail = detail.copy(steps = listOf(ActionStep(after = guide.toTarget())))
                    }
                    true
                }
            }
        }

    /** "'우유' 장보기 항목이". 질문은 남의 글이라 다시 적지 않는다. */
    private fun changed(
        action: AiAction,
        targets: List<ActionTarget>,
    ): String {
        val label = requireNotNull(action.kind.target).label
        val names = if (action.kind.target == ActionTargetType.QUESTION) "" else "${text().names(targets)} "
        return "$names$label${subjectParticle(label)}"
    }

    /** 이미 있던 것은 지금도 AI에 쓸 수 있을 때만 다룬다. */
    private fun blockedReason(
        action: AiAction,
        before: List<ActionTarget>,
    ): String? = if (before.isEmpty()) null else handlerOf(action.kind).blockedReason(action.memberId, before)

    private fun text() = ActionText(now().toKstDate())

    private fun find(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
    ): List<ActionTarget> {
        val handler = handlerOf(kind)
        val label = handler.type.label
        val all = command.all && kind !in ONE_AT_A_TIME
        if (!handler.isNamed(command) || (kind in ONE_AT_A_TIME && command.title == null && command.all)) {
            throw ActionStop(ActionStatus.INVALID, "어떤 ${label}인지 이름을 알려 주세요.")
        }
        val found = handler.find(memberId, kind, command)
        val asked = handler.nameOf(command)?.let { "'$it' " }.orEmpty()
        if (found.isEmpty()) throw ActionStop(ActionStatus.NOT_FOUND, "$asked$label${objectParticle(label)} 찾지 못했어요.")
        if (found.size > 1 && !all) {
            val text = "$asked$label${subjectParticle(label)} ${found.size}개 있어요. 어느 것인지 알려 주세요."
            throw ActionStop(ActionStatus.AMBIGUOUS, text, text().candidates(found))
        }
        if (found.size > MAX_TARGETS) throw ActionStop(ActionStatus.NOT_ALLOWED, "한 번에 ${MAX_TARGETS}개까지만 바꿀 수 있어요.")
        return found
    }
}
