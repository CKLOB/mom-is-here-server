package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.context.KST
import com.cklob.momishere.domain.ai.context.toKstDate
import com.cklob.momishere.domain.ai.context.toLifeText
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** 폰이 실행을 시작할 수 있는 시간. */
val DEVICE_WINDOW: Duration = Duration.ofMinutes(2)

/** 앱에서 폰이 대신 할 일을 켜는 화면. */
const val DEVICE_SETTINGS_LINK = "/my/phone-agent"

/** AI 서비스가 결과의 글을 여기까지만 읽는다. 확인받을 내용이 잘리면 다 보여 준 것이 아니다. */
private const val MAX_ASK_LENGTH = 300
private const val MAX_ALARM_DAYS = 30L
private const val MAX_VALUE_LENGTH = 100
private const val MAX_NAME_LENGTH = 50
private const val MAX_ITEMS = 5
private const val MAX_QUANTITY = 10

/** 이만큼 숫자가 있으면 이름이 아니라 전화번호로 본다. */
private const val PHONE_DIGITS = 7

/** 다른 사람에게 닿거나 장바구니를 바꾸는 일, 알람을 모두 지우는 일은 먼저 묻는다. */
fun DeviceCommand.needsConfirm(): Boolean =
    kind in setOf(ActionKind.SEND_SMS, ActionKind.CALL_CONTACT, ActionKind.AI_CALL, ActionKind.FILL_DELIVERY_CART) || all == true

/** 값을 확인해 폰이 할 일로 바꾼다. 값이 없거나 틀렸으면 [ActionStop]으로 멈춘다. */
fun toDeviceCommand(
    kind: ActionKind,
    command: ActionCommand,
    now: Instant,
): DeviceCommand {
    val values = command.device ?: DeviceValues()
    return when (kind) {
        ActionKind.SET_ALARM -> toAlarm(command, values, now)
        ActionKind.CANCEL_ALARM -> {
            val parsed = ParsedCommand(command)
            requireClearTime(parsed.time, values)
            DeviceCommand(kind, date = parsed.date?.toString(), time = parsed.time?.toMinute()?.toString(), all = parsed.all.takeIf { it })
        }
        ActionKind.SEND_SMS -> {
            val name = contactName(values)
            DeviceCommand(kind, name = name, body = values.body?.trim()?.ifEmpty { null } ?: invalid("보낼 내용을 알려 주세요."))
        }
        ActionKind.CALL_CONTACT -> DeviceCommand(kind, name = contactName(values))
        ActionKind.AI_CALL -> {
            val name = contactName(values)
            DeviceCommand(kind, name = name, body = values.body?.trim()?.ifEmpty { null } ?: invalid("전할 말을 알려 주세요."))
        }
        ActionKind.OPEN_APP -> toOpenApp(values)
        ActionKind.FILL_DELIVERY_CART -> {
            val items = values.items.orEmpty().map(::toItem)
            val store = text(values.store) ?: invalid("어느 가게인지 알려 주세요.")
            if (items.isEmpty()) invalid("담을 메뉴를 알려 주세요.")
            if (items.size > MAX_ITEMS) invalid("메뉴는 한 번에 ${MAX_ITEMS}가지까지 담을 수 있어요.")
            DeviceCommand(kind, store = store, items = items)
        }
        else -> error("not a device command: $kind")
    }
}

private fun toAlarm(
    command: ActionCommand,
    values: DeviceValues,
    now: Instant,
): DeviceCommand {
    val parsed = ParsedCommand(command)
    if (parsed.repeatDays != null || parsed.weekdays != null) {
        throw ActionStop(ActionStatus.NOT_ALLOWED, "반복해서 울리는 알람은 아직 맞출 수 없어요. 한 번만 울리는 알람을 말해 주세요.")
    }
    val time = parsed.time?.toMinute() ?: invalid("알람 시각을 알려 주세요.")
    requireClearTime(time, values)
    val today = now.toKstDate()

    fun on(days: Long): Instant =
        (parsed.date ?: today)
            .plusDays(days)
            .atTime(time)
            .atZone(KST)
            .toInstant()
    val at = on(0).let { if (parsed.date == null && it <= now) on(1) else it }
    if (at <= now) invalid("이미 지난 시각이라 알람을 맞추지 않았어요.")
    if (at.toKstDate() > today.plusDays(MAX_ALARM_DAYS)) invalid("알람은 ${MAX_ALARM_DAYS}일 안으로만 맞출 수 있어요.")
    return DeviceCommand(ActionKind.SET_ALARM, at = at, label = parsed.title?.let { toLifeText(it, MAX_NAME_LENGTH) })
}

/** AI가 오전인지 오후인지 모르겠다고 하면 하나를 고르게 한다. */
private fun requireClearTime(
    time: LocalTime?,
    values: DeviceValues,
) {
    if (values.amPmUnclear != true || time == null) return
    val morning = time.withHour(time.hour % 12)
    throw ActionStop(
        ActionStatus.AMBIGUOUS,
        "${spoken(morning)}가 오전인지 오후인지 알려 주세요.",
        listOf("오전 ${spoken(morning)}", "오후 ${spoken(morning)}"),
    )
}

private fun spoken(time: LocalTime): String = "${if (time.hour == 0) 12 else time.hour}시" + if (time.minute == 0) "" else " ${time.minute}분"

private fun contactName(values: DeviceValues): String {
    val name = values.name?.trim()?.ifEmpty { null } ?: invalid("누구인지 이름을 알려 주세요.")
    if (name.count(Char::isDigit) >= PHONE_DIGITS || name.none(Char::isLetter)) {
        throw ActionStop(ActionStatus.NOT_ALLOWED, "번호로는 하지 않아요. 연락처에 저장한 이름을 말해 주세요. 급하면 폰에서 바로 전화해 주세요.")
    }
    return text(name, MAX_NAME_LENGTH) ?: invalid("누구인지 이름을 알려 주세요.")
}

private fun toOpenApp(values: DeviceValues): DeviceCommand {
    val app = DeviceApp.entries.find { it.name == values.app } ?: invalid("열 수 없는 앱이라 열지 않았어요.")
    val command = DeviceCommand(ActionKind.OPEN_APP, app = app)
    return when (app) {
        DeviceApp.MAP_ROUTE -> command.copy(destination = text(values.destination) ?: invalid("어디로 가는지 알려 주세요."))
        DeviceApp.TAXI -> command.copy(destination = text(values.destination))
        DeviceApp.TRAIN -> command.copy(train = values.train?.let(::toTrain))
        DeviceApp.MAP_SEARCH, DeviceApp.VIDEO, DeviceApp.SHOPPING -> command.copy(query = text(values.query))
    }
}

private fun toTrain(train: DeviceTrain): DeviceTrain {
    val parsed = ParsedCommand(ActionCommand(ActionKind.OPEN_APP.name, date = train.date, time = train.time))
    if (train.people != null && train.people !in 1..MAX_QUANTITY) invalid("인원은 1명부터 ${MAX_QUANTITY}명까지예요.")
    return DeviceTrain(text(train.from), text(train.to), parsed.date?.toString(), parsed.time?.toMinute()?.toString(), train.people)
}

private fun toItem(item: DeliveryItem): DeliveryItem {
    val quantity = item.quantity ?: 1
    if (quantity !in 1..MAX_QUANTITY) invalid("수량은 1개부터 ${MAX_QUANTITY}개까지예요.")
    val name = text(item.name, MAX_NAME_LENGTH) ?: invalid("담을 메뉴를 알려 주세요.")
    return DeliveryItem(name, quantity, item.options?.mapNotNull { text(it, MAX_NAME_LENGTH) }?.ifEmpty { null })
}

private fun text(
    value: String?,
    maxLength: Int = MAX_VALUE_LENGTH,
): String? {
    if (value != null && value.trim().length > maxLength) invalid("말한 이름이 너무 길어서 하지 않았어요. 짧게 다시 말해 주세요.")
    return value?.let { toLifeText(it, maxLength) }
}

private fun LocalTime.toMinute(): LocalTime = truncatedTo(ChronoUnit.MINUTES)

private fun invalid(text: String): Nothing = throw ActionStop(ActionStatus.INVALID, text)

/** 폰에 줄지 묻는 글. 폰에 줄 내용을 모두 보여 준다. */
fun ActionText.askDevice(command: DeviceCommand): String {
    val text =
        "${deviceObject(command)} " +
            when (command.kind) {
                ActionKind.SEND_SMS -> "보낼까요? 내용: ${toLifeText(command.body.orEmpty(), MAX_ASK_LENGTH + 1)}"
                ActionKind.CALL_CONTACT -> "걸까요?"
                ActionKind.AI_CALL -> "전할까요? 내용: ${toLifeText(command.body.orEmpty(), MAX_ASK_LENGTH + 1)}"
                ActionKind.FILL_DELIVERY_CART -> "담을까요? 주문과 결제는 하지 않아요."
                else -> "지울까요?"
            }
    if (text.length > MAX_ASK_LENGTH) invalid("너무 길어서 하지 않았어요. 짧게 다시 말해 주세요.")
    return text
}

/** 폰에 주면서 하는 말. 아직 하지 않았으므로 했다고 하지 않는다. */
fun ActionText.giveDevice(command: DeviceCommand): String =
    when (command.kind) {
        ActionKind.SET_ALARM -> "${deviceObject(command)} 폰에 맞출게요."
        ActionKind.CANCEL_ALARM -> "${deviceObject(command)} 폰에서 지울게요."
        ActionKind.SEND_SMS -> "${deviceObject(command)} 폰에서 보낼게요. 아직 보내지 않았어요."
        ActionKind.CALL_CONTACT -> "'${command.name}' 전화 화면을 폰에서 열게요. 아직 걸지 않았어요."
        ActionKind.AI_CALL -> "폰에서 '${command.name}' 번호를 찾아 AI가 전화할게요. 아직 걸지 않았어요."
        ActionKind.OPEN_APP ->
            listOfNotNull(
                (command.destination ?: command.query)?.let { "'$it'" },
                "${deviceObject(command)} 폰에서 열게요.",
                appNote(command),
            ).joinToString(" ")
        else -> "${deviceObject(command)} 담아 볼게요. 주문과 결제는 하지 않아요."
    }

/** 폰이 알린 결과의 글. [DeviceState.result]가 없으면 시간 안에 알리지 않은 것이라 했는지 모른다. */
fun ActionText.toldByDevice(device: DeviceState): String {
    val command = device.command
    if (device.call != null) return toldByCall(command, device.call)
    val (did, not) =
        when (command.kind) {
            ActionKind.SET_ALARM -> "맞췄" to "맞추지"
            ActionKind.CANCEL_ALARM -> "지웠" to "지우지"
            ActionKind.SEND_SMS -> "보냈" to "보내지"
            ActionKind.AI_CALL -> "전했" to "전하지"
            ActionKind.FILL_DELIVERY_CART -> "담았" to "담지"
            else -> "열었" to "열지"
        }
    val what = if (command.kind == ActionKind.CALL_CONTACT) "'${command.name}' 전화 화면을" else deviceObject(command)
    val why =
        when (device.result) {
            DeviceResult.SUCCESS -> return listOfNotNull("$what ${did}어요.", doneNote(command)).joinToString(" ")
            DeviceResult.UNKNOWN, null -> return "$what ${did}는지 확인하지 못했어요. 폰에서 확인해 주세요."
            DeviceResult.REJECTED -> "폰에서 취소했어요."
            DeviceResult.NO_PERMISSION -> "폰에서 권한을 허용한 뒤 다시 말해 주세요."
            DeviceResult.FAILED -> device.reason?.text ?: "다시 말해 주세요."
        }
    return "$what $not 못했어요. $why"
}

/** AI가 건 전화의 글. 상대의 말은 요약하지 않고 그대로 옮긴다. 들었다는 말이 없으면 전했다고 하지 않는다. */
private fun toldByCall(
    command: DeviceCommand,
    call: PhoneCall,
): String {
    val who = "'${command.name}'"
    return when {
        call.outcome == null -> "$who 전화를 AI가 걸고 있어요. 끝나면 알려 드릴게요."
        call.outcome != PhoneCallOutcome.ANSWERED -> "$who: ${call.outcome.text}"
        call.said == null -> "$who: 전화는 연결됐지만 상대의 말이 없었어요. 들었는지 확인하지 못했어요."
        else -> "$who: ${call.outcome.text} 상대가 한 말: \"${call.said}\""
    }
}

fun ActionText.cancelDevice(command: DeviceCommand): String =
    deviceObject(command) +
        when (command.kind) {
            ActionKind.SEND_SMS -> " 보내지"
            ActionKind.CALL_CONTACT -> " 걸지"
            ActionKind.AI_CALL -> " 전하지"
            ActionKind.FILL_DELIVERY_CART -> " 담지"
            else -> " 지우지"
        } + " 않기로 했어요."

private fun ActionText.deviceObject(command: DeviceCommand): String =
    when (command.kind) {
        ActionKind.SET_ALARM, ActionKind.CANCEL_ALARM -> {
            val day = command.at?.toKstDate() ?: command.date?.let(LocalDate::parse)
            listOfNotNull(
                day?.let(::date),
                command.at?.toKstTime()?.toString() ?: command.time,
                command.label?.let { "'$it'" },
                "모든".takeIf { command.all == true },
                "알람을",
            ).joinToString(" ")
        }
        ActionKind.SEND_SMS -> "'${command.name}'에게 문자를"
        ActionKind.CALL_CONTACT -> "'${command.name}'에게 전화를"
        ActionKind.AI_CALL -> "'${command.name}'에게 AI가 전화해서"
        ActionKind.OPEN_APP -> "${command.app?.label}을"
        else -> {
            val items =
                command.items.orEmpty().joinToString {
                    "'${it.name}' ${it.quantity}개" + it.options?.joinToString(prefix = "(", postfix = ")").orEmpty()
                }
            "'${command.store}'의 ${items}를 배달 앱 장바구니에"
        }
    }

/** 앱을 여는 것까지만 한다. 나머지를 해 줬다고 듣지 않게 적는다. */
private fun appNote(command: DeviceCommand): String? =
    when (command.app) {
        DeviceApp.TAXI -> "호출은 앱에서 직접 해야 해요."
        DeviceApp.TRAIN -> "예매는 앱에서 직접 해야 해요."
        DeviceApp.SHOPPING -> "주문은 앱에서 직접 해야 해요."
        else -> null
    }

private fun doneNote(command: DeviceCommand): String? =
    when (command.kind) {
        ActionKind.CALL_CONTACT -> "통화 버튼은 직접 눌러 주세요."
        ActionKind.FILL_DELIVERY_CART -> "주문과 결제는 하지 않았어요."
        else -> appNote(command)
    }
