package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.context.KST
import com.cklob.momishere.domain.ai.context.toKstDate
import com.cklob.momishere.domain.ai.context.toLifeText
import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.shopping.OwnedItemResDto
import com.cklob.momishere.domain.shopping.ShoppingItemResDto
import java.text.Normalizer
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

private const val MAX_NAMES = 5

/** 명령을 하지 않고 멈춘다. 그 명령이 바꾼 것은 모두 되돌아가고 이 상태와 글로 답한다. */
class ActionStop(
    val status: ActionStatus,
    override val message: String,
    val candidates: List<String> = emptyList(),
) : RuntimeException(message)

/** 날짜와 시각을 읽은 명령. 빈 글자는 없는 값으로 본다. */
class ParsedCommand(
    command: ActionCommand,
) {
    val title: String? = text(command.title)
    val date: LocalDate? = parse(command.date, LocalDate::parse)
    val time: LocalTime? = parse(command.time, LocalTime::parse)
    val endTime: LocalTime? = parse(command.endTime, LocalTime::parse)
    val newTitle: String? = text(command.newTitle)
    val newDate: LocalDate? = parse(command.newDate, LocalDate::parse)
    val newTime: LocalTime? = parse(command.newTime, LocalTime::parse)
    val quantity: String? = text(command.quantity)
    val repeatDays: Int? = command.repeatDays
    val all: Boolean = command.all == true

    private fun text(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }

    private fun <T> parse(
        value: String?,
        parser: (String) -> T,
    ): T? =
        text(value)?.let {
            try {
                parser(it)
            } catch (e: DateTimeException) {
                throw ActionStop(ActionStatus.INVALID, "날짜나 시각이 올바르지 않아요.")
            }
        }
}

/** 말한 이름과 같은 것. 없으면 말한 이름을 포함하는 것. 공백과 대소문자 차이는 무시한다. */
fun <T> matchByTitle(
    title: String,
    items: List<T>,
    name: (T) -> String,
): List<T> {
    val asked = normalizeTitle(title)
    if (asked.isEmpty()) return emptyList()
    return items.filter { normalizeTitle(name(it)) == asked }.ifEmpty { items.filter { asked in normalizeTitle(name(it)) } }
}

private fun normalizeTitle(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFC).lowercase().filterNot { it.isWhitespace() }

fun CalendarEventResDto.toTarget() = ActionTarget(event = this)

/** 기록에서 계산한 값은 회원이 바꾼 것이 아니어도 달라지므로 뺀다. */
fun RoutineResDto.toTarget() =
    ActionTarget(
        task =
            copy(
                lastCompletedAt = lastCompletedAt?.toDbPrecision(),
                nextDueAt = nextDueAt?.toDbPrecision(),
                createdAt = createdAt.toDbPrecision(),
                recordedCycleDays = null,
                cycleSuggestion = null,
            ),
    )

fun ShoppingItemResDto.toTarget() = ActionTarget(shopping = copy(createdAt = createdAt.toDbPrecision()))

fun OwnedItemResDto.toTarget() = ActionTarget(pantry = copy(confirmedAt = confirmedAt.toDbPrecision()))

/** 방금 저장한 값은 나노초까지 있고 DB에서 다시 읽으면 마이크로초다. 드라이버와 똑같이 반올림해 두 값을 비교할 수 있게 한다. */
private fun Instant.toDbPrecision(): Instant = plusNanos(500).truncatedTo(ChronoUnit.MICROS)

fun ActionTarget.name(): String = event?.title ?: task?.name ?: shopping?.name ?: pantry?.name.orEmpty()

/** 결과의 글과 고를 이름. 날짜는 올해가 아닐 때만 연도를 붙인다. */
class ActionText(
    private val today: LocalDate,
) {
    fun date(date: LocalDate): String = (if (date.year == today.year) "" else "${date.year}년 ") + "${date.monthValue}월 ${date.dayOfMonth}일"

    /** 이름이 같은 일정과 장보기 항목을 구분할 수 있게 날짜와 수량을 붙인다. */
    fun candidates(targets: List<ActionTarget>): List<String> =
        targets.take(MAX_NAMES).map { target ->
            val hint = target.event?.let { "(${start(it)})" } ?: target.shopping?.quantity
            listOfNotNull(short(target.name()), hint).joinToString(" ")
        }

    fun names(targets: List<ActionTarget>): String =
        targets.take(MAX_NAMES).joinToString { "'${short(it.name())}'" + it.event?.let { event -> "(${period(event)})" }.orEmpty() } +
            (if (targets.size > MAX_NAMES) " 외 ${targets.size - MAX_NAMES}개" else "")

    fun done(
        kind: ActionKind,
        steps: List<ActionStep>,
    ): String {
        val what = what(kind, steps)
        val after = steps.mapNotNull { it.after }
        return when (kind) {
            ActionKind.ADD_TASK -> {
                val repeat =
                    after
                        .single()
                        .task
                        ?.cycleDays
                        ?.let { "${it}일마다 반복하고 다음" } ?: "한 번만 하고"
                "${what}을 추가했어요. $repeat 예정일은 ${due(after)}이에요."
            }
            ActionKind.UPDATE_EVENT -> "${what}을 ${names(after)}으로 바꿨어요."
            ActionKind.COMPLETE_TASK -> "${what}을 오늘 한 것으로 표시했어요."
            ActionKind.POSTPONE_TASK -> "${what}을 ${due(after)}로 미뤘어요."
            ActionKind.CHECK_SHOPPING -> "${what}을 샀다고 표시했어요."
            else -> if (kind.isDelete()) "${what}을 지웠어요." else "${what}을 추가했어요."
        }
    }

    fun ask(
        kind: ActionKind,
        steps: List<ActionStep>,
        command: ParsedCommand,
    ): String {
        val what = what(kind, steps)
        return when (kind) {
            ActionKind.UPDATE_EVENT -> {
                val changes =
                    listOfNotNull(
                        command.newTitle?.let { "이름 '${short(it)}'" },
                        command.newDate?.let { "날짜 ${date(it)}" },
                        command.newTime?.let { "시작 $it" },
                        command.endTime?.let { "끝 $it" },
                    )
                "${what}을 바꿀까요? 바꿀 값: ${changes.joinToString()}"
            }
            ActionKind.COMPLETE_TASK -> "${what}을 오늘 한 것으로 표시할까요?"
            ActionKind.POSTPONE_TASK -> "${what}을 ${date(requireNotNull(command.newDate))}로 미룰까요?"
            ActionKind.CHECK_SHOPPING -> "${what}을 샀다고 표시할까요?"
            else -> "${what}을 지울까요?"
        }
    }

    fun undone(
        kind: ActionKind,
        steps: List<ActionStep>,
    ): String = "${what(kind, steps)} ${work(kind)} 되돌렸어요."

    fun canceled(
        kind: ActionKind,
        steps: List<ActionStep>,
    ): String = "${what(kind, steps)} ${work(kind)} 하지 않기로 했어요."

    private fun what(
        kind: ActionKind,
        steps: List<ActionStep>,
    ): String {
        // 추가한 물건은 이미 있었어도 추가한 뒤의 값으로 말한다.
        val targets = steps.mapNotNull { if (kind == ActionKind.ADD_PANTRY) it.after else it.before ?: it.after }
        return "${names(targets)} ${kind.target?.label}"
    }

    private fun work(kind: ActionKind): String =
        when (kind) {
            ActionKind.UPDATE_EVENT -> "변경을"
            ActionKind.COMPLETE_TASK -> "완료 표시를"
            ActionKind.POSTPONE_TASK -> "미루기를"
            ActionKind.CHECK_SHOPPING -> "구매 표시를"
            else -> if (kind.isDelete()) "삭제를" else "추가를"
        }

    private fun due(targets: List<ActionTarget>): String =
        targets
            .first()
            .task
            ?.nextDueAt
            ?.let { date(it.toKstDate()) }
            .orEmpty()

    private fun start(event: CalendarEventResDto): String =
        "${date(event.startAt.toKstDate())} " + if (event.allDay) "종일" else event.startAt.toKstTime().toString()

    private fun period(event: CalendarEventResDto): String {
        val end = if (event.endAt.toKstDate() == event.startAt.toKstDate()) "" else "${date(event.endAt.toKstDate())} "
        return start(event) + if (event.allDay) "" else "~$end${event.endAt.toKstTime()}"
    }

    private fun short(name: String): String = toLifeText(name).orEmpty()
}

fun Instant.toKstTime(): LocalTime = atZone(KST).toLocalTime().truncatedTo(ChronoUnit.MINUTES)
