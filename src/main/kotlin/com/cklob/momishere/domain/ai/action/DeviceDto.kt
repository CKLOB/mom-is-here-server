package com.cklob.momishere.domain.ai.action

import com.fasterxml.jackson.annotation.JsonInclude
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotNull
import java.time.Instant

/** 앱이 이 폰에서 할 수 있다고 알린 일. 사용자가 앱 설정에서 켠 것만 온다 (docs/spec/ai-action.md). */
enum class DeviceCapability {
    ALARM,
    SMS,
    CALL,
    OPEN_APP,
    DELIVERY_CART,
}

/** 모르는 이름은 무시한다. null은 폰 명령을 모르는 앱이고, 빈 목록은 모두 끈 앱이다. */
fun toDeviceCapabilities(names: List<String>?): Set<DeviceCapability>? =
    names?.mapNotNull { name -> DeviceCapability.entries.find { it.name == name } }?.toSet()

/** 폰이 실행하는 명령이면 필요한 capability, server가 실행하는 명령이면 null이다. */
val ActionKind.capability: DeviceCapability?
    get() =
        when (this) {
            ActionKind.SET_ALARM, ActionKind.CANCEL_ALARM -> DeviceCapability.ALARM
            ActionKind.SEND_SMS -> DeviceCapability.SMS
            ActionKind.CALL_CONTACT -> DeviceCapability.CALL
            ActionKind.OPEN_APP -> DeviceCapability.OPEN_APP
            ActionKind.FILL_DELIVERY_CART -> DeviceCapability.DELIVERY_CART
            else -> null
        }

enum class DeviceApp(
    val label: String,
) {
    MAP_ROUTE("지도 앱"),
    MAP_SEARCH("지도 앱"),
    TAXI("택시 앱"),
    TRAIN("기차 예매 앱"),
    VIDEO("영상 앱"),
    SHOPPING("쇼핑 앱"),
}

data class DeviceTrain(
    val from: String? = null,
    val to: String? = null,
    @Schema(description = "YYYY-MM-DD", example = "2026-12-24")
    val date: String? = null,
    @Schema(description = "HH:mm", example = "09:00")
    val time: String? = null,
    val people: Int? = null,
)

data class DeliveryItem(
    val name: String? = null,
    val quantity: Int? = null,
    val options: List<String>? = null,
)

/** AI가 말에서 뽑은 폰 명령의 값. 알람의 날짜, 시각, 이름은 [ActionCommand]의 date, time, title을 쓴다. */
data class DeviceValues(
    val app: String? = null,
    val destination: String? = null,
    val query: String? = null,
    val train: DeviceTrain? = null,
    @Schema(description = "문자나 전화를 받을 사람의 이름입니다. 전화번호는 받지 않습니다.")
    val name: String? = null,
    @Schema(description = "보낼 문자 내용입니다.")
    val body: String? = null,
    val store: String? = null,
    val items: List<DeliveryItem>? = null,
    @Schema(description = "알람 시각이 오전인지 오후인지 말하지 않아 분명하지 않으면 true입니다.")
    val amPmUnclear: Boolean? = null,
)

/** 폰이 할 일 하나. [kind]에 맞는 값만 있다. */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class DeviceCommand(
    val kind: ActionKind,
    @Schema(description = "이 시각이 지나면 실행을 시작하지 않습니다.")
    val expiresAt: Instant? = null,
    @Schema(description = "SET_ALARM에서 울릴 시각입니다.")
    val at: Instant? = null,
    @Schema(description = "SET_ALARM의 이름입니다.")
    val label: String? = null,
    @Schema(description = "CANCEL_ALARM에서 지울 알람의 한국 날짜입니다.", example = "2026-12-24")
    val date: String? = null,
    @Schema(description = "CANCEL_ALARM에서 지울 알람의 한국 시각입니다.", example = "07:00")
    val time: String? = null,
    @Schema(description = "CANCEL_ALARM에서 맞는 알람을 모두 지우면 true입니다.")
    val all: Boolean? = null,
    @Schema(description = "CANCEL_ALARM에서 지울 알람을 맞춘 명령의 actionId입니다. 있으면 이것만 봅니다.")
    val alarmActionId: Long? = null,
    @Schema(description = "SEND_SMS와 CALL_CONTACT에서 폰의 연락처로 찾을 이름입니다.")
    val name: String? = null,
    val body: String? = null,
    val app: DeviceApp? = null,
    val destination: String? = null,
    val query: String? = null,
    val train: DeviceTrain? = null,
    val store: String? = null,
    val items: List<DeliveryItem>? = null,
)

enum class DeviceResult {
    SUCCESS,

    /** 사용자가 폰에서 하지 않기로 했다. */
    REJECTED,
    NO_PERMISSION,
    FAILED,

    /** 앱은 열었지만 끝까지 했는지 폰도 모른다. */
    UNKNOWN,
}

/** 폰이 하지 못한 이유. 앱이 번호나 이름을 보내지 못하게 정해진 값만 받는다. */
enum class DeviceReason(
    val status: ActionStatus,
    val text: String,
) {
    CONTACT_NOT_FOUND(ActionStatus.NOT_FOUND, "연락처에서 찾지 못했어요."),
    NUMBER_BLOCKED(ActionStatus.NOT_ALLOWED, "긴급번호나 유료 번호에는 하지 않아요."),
    NO_SIM(ActionStatus.FAILED, "폰의 유심과 신호를 확인해 주세요."),
    APP_NOT_INSTALLED(ActionStatus.FAILED, "폰에 앱이 없어요. 설치한 뒤 다시 말해 주세요."),
    ALARM_NOT_FOUND(ActionStatus.NOT_FOUND, "폰에 맞는 알람이 없어요."),
    MANY_ALARMS(ActionStatus.FAILED, "맞는 알람이 여러 개예요. 몇 시 알람인지 다시 말해 주세요."),
    STORE_NOT_FOUND(ActionStatus.NOT_FOUND, "배달 앱에서 가게를 찾지 못했어요."),
    MENU_NOT_FOUND(ActionStatus.NOT_FOUND, "가게에서 메뉴를 찾지 못했어요."),
    SOLD_OUT(ActionStatus.FAILED, "품절이에요."),
    OPTION_REQUIRED(ActionStatus.FAILED, "꼭 골라야 하는 옵션이 있어요. 배달 앱에서 골라 주세요."),
    OTHER_STORE_IN_CART(ActionStatus.FAILED, "장바구니에 다른 가게 메뉴가 있어요."),
    STOPPED(ActionStatus.FAILED, "중간에 멈췄어요."),
}

data class DeviceResultReqDto(
    @field:NotNull(message = "result는 필수입니다.")
    val result: DeviceResult?,
    @Schema(description = "FAILED의 이유입니다. 정해진 값이 아니면 무시합니다.", example = "CONTACT_NOT_FOUND")
    val reason: String? = null,
)

/** 폰에 맡기는 일의 기록. [requestedAt]이 있으면 폰에 준 것이고, 그 값은 끝난 뒤 되돌릴 순서([AiAction.executedAt])가 된다. */
data class DeviceState(
    val command: DeviceCommand,
    val requestedAt: Instant? = null,
    val result: DeviceResult? = null,
    val reason: DeviceReason? = null,
    /** 알람 되돌리기면 그 알람을 맞춘 기록의 ID. */
    val undoOf: Long? = null,
)
