package com.cklob.momishere.domain.ai.action

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

/** 명령이 다루는 대상. [label]은 모두 받침으로 끝나 뒤에 '을'을 붙인다. */
enum class ActionTargetType(
    val label: String,
) {
    EVENT("일정"),
    TASK("할 일"),
    SHOPPING("장보기 항목"),
    PANTRY("집에 있는 물건"),
}

/** 말로 시킬 수 있는 일. [target]이 null이면 앞에서 한 일이나 물어본 일에 대한 명령이다. */
enum class ActionKind(
    val target: ActionTargetType? = null,
) {
    ADD_EVENT(ActionTargetType.EVENT),
    UPDATE_EVENT(ActionTargetType.EVENT),
    DELETE_EVENT(ActionTargetType.EVENT),
    ADD_TASK(ActionTargetType.TASK),
    COMPLETE_TASK(ActionTargetType.TASK),
    POSTPONE_TASK(ActionTargetType.TASK),
    DELETE_TASK(ActionTargetType.TASK),
    ADD_SHOPPING(ActionTargetType.SHOPPING),
    CHECK_SHOPPING(ActionTargetType.SHOPPING),
    DELETE_SHOPPING(ActionTargetType.SHOPPING),
    ADD_PANTRY(ActionTargetType.PANTRY),
    DELETE_PANTRY(ActionTargetType.PANTRY),
    CONFIRM,
    CANCEL,
    UNDO,
    ;

    fun isDelete(): Boolean = name.startsWith("DELETE_")
}

enum class ActionStatus {
    DONE,
    NEEDS_CONFIRM,
    AMBIGUOUS,
    NOT_FOUND,
    INVALID,
    NOT_ALLOWED,
    FAILED,
}

/**
 * AI가 말에서 뽑은 명령 하나 (docs/spec/ai-action.md). AI는 ID를 모르고 이름과 날짜만 말한다.
 * 날짜와 시각이 틀려도 그 명령만 INVALID로 답하도록 문자열로 받는다.
 */
data class ActionCommand(
    val kind: String,
    val title: String? = null,
    @Schema(description = "YYYY-MM-DD", example = "2026-12-24")
    val date: String? = null,
    @Schema(description = "HH:mm", example = "15:00")
    val time: String? = null,
    val endTime: String? = null,
    val newTitle: String? = null,
    val newDate: String? = null,
    val newTime: String? = null,
    val quantity: String? = null,
    @Schema(description = "ADD_TASK에서 며칠마다 반복할지입니다. 없으면 한 번만 할 일입니다.", example = "7")
    val repeatDays: Int? = null,
    @Schema(description = "여러 개를 뜻하면 true입니다.")
    val all: Boolean? = null,
)

data class ActionResult(
    @Schema(description = "한 일의 kind입니다. 하지 못했으면 받은 명령의 kind입니다.")
    val kind: String,
    val status: ActionStatus,
    @Schema(description = "무엇을 했는지 사실만 적은 한국어 글입니다.")
    val text: String,
    @Schema(description = "되돌리거나 확인할 때 씁니다. 하지 않은 일이면 null입니다.")
    val actionId: Long? = null,
    val undoable: Boolean = false,
    @Schema(description = "AMBIGUOUS일 때 고를 이름들입니다. 최대 5개입니다.")
    val candidates: List<String> = emptyList(),
)

data class CallActionsReqDto(
    @Schema(description = "요청마다 새로 만드는 값입니다. 다시 보낼 때는 같은 값을 보냅니다.")
    @field:NotBlank(message = "requestId는 필수입니다.")
    @field:Size(max = 64, message = "requestId는 64자 이하여야 합니다.")
    val requestId: String,
    val commands: List<ActionCommand>,
)

data class CallActionsResDto(
    val results: List<ActionResult>,
)
