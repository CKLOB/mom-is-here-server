package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.knowhow.family.FamilyRecipeIngredientDto
import com.fasterxml.jackson.annotation.JsonInclude
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

/** 명령이 다루는 대상. */
enum class ActionTargetType(
    val label: String,
) {
    EVENT("일정"),
    TASK("할 일"),
    SHOPPING("장보기 항목"),
    PANTRY("집에 있는 물건"),
    TIP("노하우"),
    FAMILY_RECIPE("가족 레시피나 팁"),
    GUIDE("생활 가이드"),
    GUIDE_ITEM("생활 가이드 항목"),
    BILL("고정 지출"),
    QUESTION("질문"),
    POST("소식"),
    DEVICE("폰이 할 일"),
}

/**
 * 말로 시킬 수 있는 일. [target]이 null이면 앞에서 한 일이나 물어본 일에 대한 명령이다.
 * 공개하거나 가족과 나눈 글은 검토, 승인, 다른 사람의 저장이 돌아오지 않아 고치기와 지우기를 되돌리지 않는다([undoable]).
 * 보낸 답도 거둘 수 없고, 지운 소식은 사진과 신고를 되살릴 수 없다.
 */
enum class ActionKind(
    val target: ActionTargetType? = null,
    val undoable: Boolean = true,
) {
    ADD_EVENT(ActionTargetType.EVENT),
    UPDATE_EVENT(ActionTargetType.EVENT),
    DELETE_EVENT(ActionTargetType.EVENT),
    ADD_TASK(ActionTargetType.TASK),
    COMPLETE_TASK(ActionTargetType.TASK),

    /** [COMPLETE_TASK]에 맞는 할 일이 없고 일정이 있을 때 server가 고른다. 명령으로 받지 않고 결과의 kind로도 주지 않는다. */
    COMPLETE_EVENT(ActionTargetType.EVENT),
    POSTPONE_TASK(ActionTargetType.TASK),
    DELETE_TASK(ActionTargetType.TASK),
    UPDATE_TASK(ActionTargetType.TASK),
    ADD_SHOPPING(ActionTargetType.SHOPPING),
    CHECK_SHOPPING(ActionTargetType.SHOPPING),
    DELETE_SHOPPING(ActionTargetType.SHOPPING),
    UPDATE_SHOPPING(ActionTargetType.SHOPPING),
    ADD_PANTRY(ActionTargetType.PANTRY),
    DELETE_PANTRY(ActionTargetType.PANTRY),
    UPDATE_PANTRY(ActionTargetType.PANTRY),
    ADD_TIP(ActionTargetType.TIP),
    UPDATE_TIP(ActionTargetType.TIP, undoable = false),
    DELETE_TIP(ActionTargetType.TIP, undoable = false),
    SAVE_TIP(ActionTargetType.TIP),
    UNSAVE_TIP(ActionTargetType.TIP),
    ADD_FAMILY_RECIPE(ActionTargetType.FAMILY_RECIPE),
    UPDATE_FAMILY_RECIPE(ActionTargetType.FAMILY_RECIPE, undoable = false),
    DELETE_FAMILY_RECIPE(ActionTargetType.FAMILY_RECIPE, undoable = false),
    ADD_GUIDE(ActionTargetType.GUIDE),
    DELETE_GUIDE(ActionTargetType.GUIDE),
    CHECK_GUIDE_ITEM(ActionTargetType.GUIDE_ITEM),
    ADD_BILL(ActionTargetType.BILL),
    UPDATE_BILL(ActionTargetType.BILL),
    PAY_BILL(ActionTargetType.BILL),
    DELETE_BILL(ActionTargetType.BILL),
    ASK_PARENT(ActionTargetType.QUESTION),
    ANSWER_PARENT(ActionTargetType.QUESTION, undoable = false),
    ADD_POST(ActionTargetType.POST),
    UPDATE_POST(ActionTargetType.POST),
    DELETE_POST(ActionTargetType.POST, undoable = false),
    SET_ALARM(ActionTargetType.DEVICE),
    CANCEL_ALARM(ActionTargetType.DEVICE, undoable = false),
    SEND_SMS(ActionTargetType.DEVICE, undoable = false),
    CALL_CONTACT(ActionTargetType.DEVICE, undoable = false),

    /** AI가 대신 전화해 말을 전한다. 폰은 번호만 찾아 주고 전화는 server가 건다 (ADR 0035). */
    AI_CALL(ActionTargetType.DEVICE, undoable = false),
    OPEN_APP(ActionTargetType.DEVICE, undoable = false),
    FILL_DELIVERY_CART(ActionTargetType.DEVICE, undoable = false),
    CONFIRM,
    CANCEL,
    UNDO,
    ;

    fun isAdd(): Boolean = name.startsWith("ADD_") || this == ASK_PARENT

    fun isDelete(): Boolean = name.startsWith("DELETE_")
}

enum class ActionStatus {
    DONE,
    NEEDS_CONFIRM,

    /** 폰에 맡겼고 아직 결과를 듣지 못했다. */
    WAITING_DEVICE,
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
    @Schema(description = "ADD_TASK와 UPDATE_TASK에서 며칠마다 반복할지입니다. ADD_TASK에 없으면 한 번만 할 일입니다.", example = "7")
    val repeatDays: Int? = null,
    @Schema(description = "ADD_TASK와 UPDATE_TASK에서 매주 반복할 요일 전체입니다. repeatDays와 함께 보내지 않습니다.", example = "[\"TUESDAY\", \"THURSDAY\"]")
    val weekdays: List<String>? = null,
    @Schema(description = "반복하는 ADD_TASK와 ADD_EVENT의 장소입니다. 100자 이하입니다.", example = "강남역")
    val location: String? = null,
    @Schema(description = "노하우, 가족 팁, 질문, 답, 소식의 본문입니다. CHECK_GUIDE_ITEM에서는 체크할 항목입니다.")
    val body: String? = null,
    @Schema(description = "가족 레시피의 재료입니다.")
    val ingredients: List<FamilyRecipeIngredientDto>? = null,
    @Schema(description = "가족 레시피의 조리 단계를 순서대로 담습니다.")
    val steps: List<String>? = null,
    @Schema(description = "질문, 답, 소식을 받을 사람의 이름이나 호칭입니다.", example = "엄마")
    val person: String? = null,
    @Schema(description = "고정 지출의 금액(원)입니다.", example = "500000")
    val amount: Long? = null,
    @Schema(description = "고정 지출을 매달 내는 날(1~31)입니다.", example = "25")
    val dayOfMonth: Int? = null,
    @Schema(description = "여러 개를 뜻하면 true입니다.")
    val all: Boolean? = null,
    @Schema(description = "폰이 실행하는 명령의 값입니다.")
    val device: DeviceValues? = null,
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
    @Schema(description = "WAITING_DEVICE일 때 폰이 할 일입니다. 시간이 지났거나 결과를 알린 뒤에는 없습니다.")
    @field:JsonInclude(JsonInclude.Include.NON_NULL)
    val device: DeviceCommand? = null,
    @Schema(description = "앱에서 켜야 할 수 있는 일이면 설정 화면의 경로입니다.", example = "/my/phone-agent")
    @field:JsonInclude(JsonInclude.Include.NON_NULL)
    val deepLink: String? = null,
)

/** 가족이 쓴 글이 든 결과인지. 이 결과로 한 답변은 동의 철회나 연결 끊기 뒤에 AI에 다시 보내지 않게 표시한다 (ADR 0028). */
fun List<ActionResult>.quotesFamily(): Boolean = any { it.kind == ActionKind.ANSWER_PARENT.name }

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
