package com.cklob.momishere.domain.ai.action

import jakarta.validation.Validator
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * 한 대상의 명령을 실행하는 방법. 새 대상은 [ActionTargetType]을 더하고 이것을 구현하면 된다.
 * 묻기, 확인, 되돌리기의 순서와 기록은 [AiActionService]가 한다. 값의 검증과 저장은 각 도메인 서비스가 한다.
 * 모두 회원별로 줄 세운 트랜잭션 안에서 부르므로 외부 호출을 하지 않는다.
 */
interface ActionHandler {
    val type: ActionTargetType

    /** 회원이 부른 이름. 결과의 글에 쓴다. */
    fun nameOf(command: ParsedCommand): String? = command.title

    /** 무엇인지 고를 만큼 말했는지. 아니면 찾지 않고 이름을 묻는다. */
    fun isNamed(command: ParsedCommand): Boolean = nameOf(command) != null || command.all

    /** 명령에 맞는 본인의 것. 하나로 고르지 못해도 모두 돌려준다. */
    fun find(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
    ): List<ActionTarget>

    /** [target]의 지금 값. 없어졌으면 null이다. 예외를 던지면 함께 한 일까지 되돌아가므로 던지지 않는다. */
    fun findCurrent(
        memberId: Long,
        target: ActionTarget,
    ): ActionTarget?

    /** 값을 확인하고, 저장하는 함수를 돌려준다. 값이 틀렸으면 여기서 멈춘다. [target]은 추가할 때만 null이다. */
    fun prepare(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
        target: ActionTarget?,
    ): () -> ActionStep

    /** 남에게 보이는 일이면 누가 받거나 볼 수 있는지. 있으면 먼저 묻고, 그 뒤에 달라졌거나 [ActionStop]으로 멈추면 하지 않는다. */
    fun audience(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
        target: ActionTarget?,
    ): ActionAudience? = null

    /** [executedAt]에 한 일 하나를 원래 값으로 되돌린다. */
    fun revert(
        memberId: Long,
        step: ActionStep,
        executedAt: Instant,
    )

    /** 이미 있는 [targets]를 다룰 수 없는 이유. 다룰 수 있으면 null이다. */
    fun blockedReason(
        memberId: Long,
        targets: List<ActionTarget>,
    ): String? = null
}

/** 이름이 같은 다른 사람으로 바뀐 것도 알 수 있게 회원 ID를 함께 견준다. */
data class ActionAudience(
    val text: String,
    val memberIds: Set<Long> = emptySet(),
)

fun nothingToChange() = ActionStop(ActionStatus.INVALID, "무엇을 어떻게 바꿀지 알려 주세요.")

/** 요청 DTO의 제약을 컨트롤러와 똑같이 확인한다. */
fun <T : Any> Validator.requireValid(reqDto: T): T {
    validate(reqDto).firstOrNull()?.let { throw ActionStop(ActionStatus.INVALID, it.message) }
    return reqDto
}

/** 밀리초로 잘라, 실행 시각을 저장한 뒤에도 그다음에 생긴 기록보다 늦어지지 않게 한다. */
fun Clock.nowMillis(): Instant = instant().truncatedTo(ChronoUnit.MILLIS)
