package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.context.toKstDate
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Instant

private const val OFF = "할 수 없는 일이라 하지 않았어요."
private const val WAITING = "폰이 아직 결과를 알리지 않아서 되돌릴 수 없어요. 폰에서 확인해 주세요."

/** 폰에 준 일인지. 아직 확인을 기다리면 아니다. */
fun AiAction.isGiven(): Boolean = detail?.device?.requestedAt != null

/**
 * 폰이 실행하는 명령 (#290, ADR 0029). server는 실행하지 않고 할 일을 준 뒤 폰이 알린 결과만 기록한다.
 * [AiActionService]가 회원별로 줄 세운 트랜잭션 안에서 부른다.
 */
class DeviceActions(
    private val actionRepository: AiActionRepository,
    private val properties: AiActionProperties,
    private val phoneCall: PhoneCallProperties,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** [asked]를 하려는데 [kind]를 이 앱에 맡길 수 없으면 그 이유. 폰 명령이 아니거나 맡길 수 있으면 null이다. */
    fun blocked(
        asked: ActionKind,
        kind: ActionKind,
        capabilities: Set<DeviceCapability>?,
    ): ActionResult? {
        val needed = kind.capability
        val link = DEVICE_SETTINGS_LINK.takeIf { needed != DeviceCapability.ALARM }
        return when {
            needed == null -> null
            !usable(kind) -> refused(asked, OFF, ActionStatus.INVALID)
            capabilities == null -> refused(asked, "이 폰에서는 아직 할 수 없는 일이에요. 앱을 최신 버전으로 바꿔 주세요.").copy(deepLink = link)
            needed in capabilities -> null
            link == null -> refused(asked, "이 폰에서는 알람을 맞출 수 없어요. 폰의 알람 권한을 확인해 주세요.")
            else -> refused(asked, "앱 설정에서 꺼져 있어서 하지 않았어요. 설정의 폰에서 대신 해주기에서 켜 주세요.").copy(deepLink = link)
        }
    }

    fun start(
        request: AiActionRequest,
        kind: ActionKind,
        command: ActionCommand,
    ): ActionResult {
        val device = toDeviceCommand(kind, command, now())
        val detail = ActionDetail(command.copy(device = null), emptyList(), device = DeviceState(device))
        val action = AiAction(request.memberId, requireNotNull(request.id), kind, AiActionState.PENDING, detail, request.createdAt)
        if (!device.needsConfirm()) return give(action, kind, request.createdAt)
        val text = text().askDevice(device)
        return ActionResult(kind.name, ActionStatus.NEEDS_CONFIRM, text, actionId = actionRepository.save(action).id)
    }

    fun confirm(
        action: AiAction,
        requestedAt: Instant,
    ): ActionResult = if (usable(action.kind)) give(action, ActionKind.CONFIRM, requestedAt) else refused(ActionKind.CONFIRM, OFF)

    private fun give(
        action: AiAction,
        asked: ActionKind,
        requestedAt: Instant,
    ): ActionResult {
        val detail = requireNotNull(action.detail)
        val device = requireNotNull(detail.device)
        val command = device.command.copy(expiresAt = now() + DEVICE_WINDOW)
        action.state = AiActionState.WAITING
        action.detail = detail.copy(device = device.copy(command = command, requestedAt = requestedAt))
        return result(actionRepository.save(action), asked.name)
    }

    /** 처음 알린 결과만 기록하고 지금 상태를 준다. */
    fun report(
        action: AiAction,
        reqDto: DeviceResultReqDto,
    ): ActionResult {
        val result = requireNotNull(reqDto.result)
        when {
            action.state != AiActionState.WAITING -> Unit
            action.kind == ActionKind.AI_CALL && result == DeviceResult.SUCCESS -> call(action, reqDto.phoneNumber)
            else -> settle(action, result, reqDto.reason)
        }
        return result(action)
    }

    /** 폰이 찾은 번호로 걸 수 있으면 [PhoneCallWorker]에 넘긴다. 늦게 온 번호에는 걸지 않는다. 회원이 이미 포기했을 수 있다. */
    private fun call(
        action: AiAction,
        phoneNumber: String?,
    ) {
        val number = toPhoneNumber(phoneNumber)
        val blocked =
            when {
                !usable(action.kind) || !isWaiting(action) -> DeviceReason.STOPPED
                number == null -> DeviceReason.NUMBER_BLOCKED
                !phoneCall.allows(number) -> DeviceReason.NUMBER_NOT_ALLOWED
                countCalls(action.memberId) >= phoneCall.dailyLimit -> DeviceReason.DAILY_LIMIT
                else -> null
            }
        if (blocked != null) return settle(action, DeviceResult.FAILED, blocked.name)
        val detail = requireNotNull(action.detail)
        action.state = AiActionState.CALLING
        action.detail = detail.copy(device = requireNotNull(detail.device).copy(call = PhoneCall(number, now())))
    }

    /** 실행 기록을 24시간 두므로 남은 것이 하루에 건 것이다. */
    private fun countCalls(memberId: Long): Int =
        actionRepository.findAllByMemberIdAndKind(memberId, ActionKind.AI_CALL).count { it.detail?.device?.call != null }

    /** 거는 중인 전화를 바꾼다. 결과가 정해지면 닫고 전할 말을 지운다. */
    fun updateCall(
        action: AiAction,
        change: (PhoneCall) -> PhoneCall,
    ): ActionResult {
        val detail = requireNotNull(action.detail)
        val device = requireNotNull(detail.device)
        val call = change(requireNotNull(device.call))
        val done = call.outcome != null
        val command = if (done) device.command.copy(body = null) else device.command
        action.detail = detail.copy(device = device.copy(command = command, call = call))
        if (done) action.state = if (call.outcome == PhoneCallOutcome.ANSWERED) AiActionState.DONE else AiActionState.CANCELED
        if (action.state == AiActionState.DONE) action.executedAt = device.requestedAt
        return result(action)
    }

    private fun usable(kind: ActionKind): Boolean = properties.deviceUsable && (kind != ActionKind.AI_CALL || phoneCall.usable)

    private fun settle(
        action: AiAction,
        result: DeviceResult,
        reason: String?,
    ) {
        val detail = requireNotNull(action.detail)
        val device = requireNotNull(detail.device)
        val known = DeviceReason.entries.find { result == DeviceResult.FAILED && it.name == reason }
        // 문자 내용은 더 쓸 일이 없다.
        action.detail = detail.copy(device = device.copy(command = device.command.copy(body = null), result = result, reason = known))
        if (result == DeviceResult.SUCCESS) {
            action.state = AiActionState.DONE
            if (device.undoOf == null) {
                action.executedAt = device.requestedAt
            } else {
                actionRepository.findByIdAndMemberId(device.undoOf, action.memberId)?.close(AiActionState.UNDONE)
            }
        } else {
            action.state = AiActionState.CANCELED
        }
        log.info("AI action device kind={} result={} reason={}", action.kind, result, known)
    }

    /** 폰에 준 일의 지금 상태. 폰이 할 일은 아직 시작할 수 있을 때만 준다. */
    fun result(
        action: AiAction,
        kind: String = if (action.detail?.device?.undoOf == null) action.kind.name else ActionKind.UNDO.name,
    ): ActionResult {
        val device = requireNotNull(action.detail?.device)
        val waiting = isWaiting(action)
        val undoable = action.state == AiActionState.DONE && action.kind.undoable && !isPast(device.command)
        val calling = action.state == AiActionState.CALLING
        val status =
            when (device.result) {
                DeviceResult.SUCCESS -> ActionStatus.DONE
                DeviceResult.REJECTED, DeviceResult.NO_PERMISSION -> ActionStatus.NOT_ALLOWED
                DeviceResult.FAILED -> device.reason?.status ?: ActionStatus.FAILED
                DeviceResult.UNKNOWN -> ActionStatus.FAILED
                null ->
                    when {
                        waiting || calling -> ActionStatus.WAITING_DEVICE
                        action.state == AiActionState.DONE -> ActionStatus.DONE
                        else -> ActionStatus.FAILED
                    }
            }
        val needsSetting = device.result == DeviceResult.NO_PERMISSION && action.kind.capability != DeviceCapability.ALARM
        return ActionResult(
            kind = kind,
            status = status,
            text = if (waiting) text().giveDevice(device.command) else text().toldByDevice(device),
            actionId = action.id.takeIf { waiting || calling || undoable },
            undoable = undoable,
            device = device.command.takeIf { waiting },
            deepLink = DEVICE_SETTINGS_LINK.takeIf { needsSetting },
        )
    }

    /** 알람을 지우는 일을 폰에 맡긴다. 폰은 actionId마다 한 번만 실행하므로 기록을 새로 만든다. */
    fun undo(action: AiAction): ActionResult {
        val alarm = requireNotNull(action.detail?.device).command
        val reason =
            when {
                !properties.deviceUsable -> OFF
                !action.kind.undoable -> "폰에서 한 일은 되돌릴 수 없어요."
                action.state == AiActionState.WAITING -> WAITING
                action.state != AiActionState.DONE -> "하지 않은 일이라 되돌릴 수 없어요."
                isPast(alarm) -> "이미 울린 알람이라 되돌릴 수 없어요."
                else -> null
            }
        if (reason != null) return refused(ActionKind.UNDO, reason)
        findAllWaiting(action.memberId).find { it.detail?.device?.undoOf == action.id }?.let { return result(it) }
        val command = DeviceCommand(ActionKind.CANCEL_ALARM, at = alarm.at, label = alarm.label, alarmActionId = action.id)
        val device = DeviceState(command, undoOf = action.id)
        val detail = ActionDetail(ActionCommand(command.kind.name), emptyList(), device = device)
        return give(
            AiAction(action.memberId, action.requestId, command.kind, AiActionState.PENDING, detail, now()),
            ActionKind.UNDO,
            now(),
        )
    }

    /** 가장 최근에 한 일의 시각([since])보다 나중에 폰에 맡겨 아직 기다리는 일이 있으면 되돌리지 않고 멈춘다. */
    fun requireNoneWaiting(
        request: AiActionRequest,
        since: Instant?,
    ) {
        val busy =
            findAllWaiting(request.memberId).any {
                val device = it.detail?.device
                device?.undoOf == null && it.requestId != request.id && (since == null || device?.requestedAt?.isAfter(since) == true)
            }
        if (busy) throw ActionStop(ActionStatus.NOT_ALLOWED, WAITING)
    }

    private fun findAllWaiting(memberId: Long): List<AiAction> =
        actionRepository.findAllByMemberIdAndStateOrderById(memberId, AiActionState.WAITING).filter(::isWaiting)

    private fun isWaiting(action: AiAction): Boolean {
        val expiresAt =
            action.detail
                ?.device
                ?.command
                ?.expiresAt
        return action.state == AiActionState.WAITING && expiresAt?.isAfter(now()) == true
    }

    /** 폰에 줬고 폰이 맞추지 못했다고 하지 않은, 아직 울리지 않은 알람인지. 결과를 아직 알리지 않은 것도 맞춘 것일 수 있다. */
    fun isUpcomingAlarm(action: AiAction): Boolean {
        val alarm = action.detail?.device?.command ?: return false
        val live = action.state == AiActionState.WAITING || action.state == AiActionState.DONE
        return action.kind == ActionKind.SET_ALARM && live && !isPast(alarm)
    }

    private fun isPast(alarm: DeviceCommand): Boolean = alarm.at?.isAfter(now()) != true

    private fun refused(
        kind: ActionKind,
        text: String,
        status: ActionStatus = ActionStatus.NOT_ALLOWED,
    ) = ActionResult(kind.name, status, text)

    private fun now(): Instant = clock.nowMillis()

    private fun text() = ActionText(now().toKstDate())
}
