package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.context.KST
import com.cklob.momishere.domain.ai.context.toKstDate
import com.cklob.momishere.domain.ai.context.toLifeText
import com.cklob.momishere.domain.bill.BillResDto
import com.cklob.momishere.domain.bill.nextDueOn
import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.connect.ParentQuestionResDto
import com.cklob.momishere.domain.knowhow.family.ApprovalStatus
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeIngredientDto
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeKind
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeResDto
import com.cklob.momishere.domain.knowhow.guide.GuideResDto
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.share.SharedPostResDto
import com.cklob.momishere.domain.shopping.OwnedItemResDto
import com.cklob.momishere.domain.shopping.ShoppingItemResDto
import java.text.Normalizer
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

private const val MAX_NAMES = 5

private const val MAX_QUESTION_LENGTH = 30

private const val MAX_LOCATION_LENGTH = 100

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
    val weekdays: Set<DayOfWeek>? =
        command.weekdays
            ?.map(::weekday)
            ?.toSet()
            ?.ifEmpty { null }
    val location: String? =
        text(command.location)?.also {
            if (it.length > MAX_LOCATION_LENGTH) throw ActionStop(ActionStatus.INVALID, "장소는 ${MAX_LOCATION_LENGTH}자 이하여야 해요.")
        }
    val body: String? = text(command.body)
    val ingredients: List<FamilyRecipeIngredientDto>? = command.ingredients?.ifEmpty { null }
    val steps: List<String>? = command.steps?.mapNotNull(::text)?.ifEmpty { null }
    val person: String? = text(command.person)
    val amount: Long? = command.amount
    val dayOfMonth: Int? = command.dayOfMonth
    val all: Boolean = command.all == true

    /** 재료나 순서를 말했으면 레시피, 아니면 팁이다. */
    fun recipeKind(): FamilyRecipeKind = if (ingredients == null && steps == null) FamilyRecipeKind.TIP else FamilyRecipeKind.RECIPE

    fun requireTitle(): String = title ?: throw ActionStop(ActionStatus.INVALID, "이름을 알려 주세요.")

    private fun weekday(name: String): DayOfWeek =
        DayOfWeek.entries.find { it.name == name } ?: throw ActionStop(ActionStatus.INVALID, "반복할 요일이 올바르지 않아요.")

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

/** 완료한 시각은 일정의 JSON에 들어가지 않아 따로 남긴다. */
fun CalendarEventResDto.toTarget() = ActionTarget(event = copy(completedAt = null), eventCompletedAt = completedAt?.toDbPrecision())

/** 기록에서 계산한 값은 회원이 바꾼 것이 아니어도 달라지므로 뺀다. 시각과 장소는 루틴의 JSON에 들어가지 않아 따로 남긴다. */
fun RoutineResDto.toTarget() =
    ActionTarget(
        task =
            copy(
                lastCompletedAt = lastCompletedAt?.toDbPrecision(),
                nextDueAt = nextDueAt?.toDbPrecision(),
                createdAt = createdAt.toDbPrecision(),
                recordedCycleDays = null,
                cycleSuggestion = null,
                repeatTime = null,
                location = null,
            ),
        taskRepeatTime = repeatTime,
        taskLocation = location,
    )

fun ShoppingItemResDto.toTarget() = ActionTarget(shopping = copy(createdAt = createdAt.toDbPrecision()))

fun OwnedItemResDto.toTarget() = ActionTarget(pantry = copy(confirmedAt = confirmedAt.toDbPrecision()))

/** 가족의 승인은 내용이 바뀐 것이 아니므로 뺀다. */
fun FamilyRecipeResDto.toTarget() =
    ActionTarget(familyRecipe = copy(status = ApprovalStatus.PENDING, reviewedByMemberId = null, createdAt = createdAt.toDbPrecision()))

fun GuideResDto.toTarget() = ActionTarget(guide = copy(createdAt = createdAt.toDbPrecision()))

fun BillResDto.toTarget() = ActionTarget(bill = ActionBill(id, name, amount, dayOfMonth, remindDaysBefore, paidThrough))

fun ParentQuestionResDto.toTarget(asker: String?) =
    ActionTarget(question = ActionQuestion(id, excerpt(question, MAX_QUESTION_LENGTH), asker, answered = parentAnswer != null))

fun SharedPostResDto.toTarget() = ActionTarget(post = ActionPost(id, caption, hasImage, createdAt.toKstDate()))

/** 방금 저장한 값은 나노초까지 있고 DB에서 다시 읽으면 마이크로초다. 드라이버와 똑같이 반올림해 두 값을 비교할 수 있게 한다. */
private fun Instant.toDbPrecision(): Instant = plusNanos(500).truncatedTo(ChronoUnit.MICROS)

fun ActionTarget.name(): String =
    event?.title ?: task?.name ?: shopping?.name ?: pantry?.name ?: tip?.title ?: familyRecipe?.title ?: guide?.title
        ?: guideItem?.content ?: bill?.name ?: question?.question ?: post?.caption.orEmpty()

/** 결과의 글과 고를 이름. 날짜는 올해가 아닐 때만 연도를 붙인다. */
class ActionText(
    private val today: LocalDate,
) {
    fun date(date: LocalDate): String = (if (date.year == today.year) "" else "${date.year}년 ") + "${date.monthValue}월 ${date.dayOfMonth}일"

    /** 이름이 같은 일정과 장보기 항목을 구분할 수 있게 날짜와 수량을 붙인다. 할 일은 일정과 함께 있을 때만 붙인다. */
    fun candidates(targets: List<ActionTarget>): List<String> {
        val mixed = targets.any { it.event != null } && targets.any { it.task != null }
        return targets.take(MAX_NAMES).map { target ->
            val hint =
                target.event?.let { "(${start(it)})" }
                    ?: target.task?.takeIf { mixed }?.let { "(할 일 ${due(listOf(target))})" }
                    ?: target.guide?.let { "(${date(it.createdAt.toKstDate())})" }
                    ?: target.guideItem?.let { "(${short(it.guideTitle)})" }
                    ?: target.bill?.let { "(매달 ${it.dayOfMonth}일)" }
                    ?: target.question?.asker?.let { "($it)" }
                    ?: target.post?.let { "(${date(it.postedOn)})" }
                    ?: target.shopping?.quantity
            listOfNotNull(short(target.name()), hint).joinToString(" ")
        }
    }

    fun names(targets: List<ActionTarget>): String =
        targets.take(MAX_NAMES).joinToString { "'${short(it.name())}'" + it.event?.let { event -> "(${period(event)})" }.orEmpty() } +
            (if (targets.size > MAX_NAMES) " 외 ${targets.size - MAX_NAMES}개" else "")

    fun done(
        kind: ActionKind,
        detail: ActionDetail,
    ): String {
        val what = whatToDo(kind, detail)
        val after = detail.steps.mapNotNull { it.after }
        return when (kind) {
            ActionKind.ADD_TASK -> {
                val added = after.single()
                val repeat = repeat(added)?.let { "$it 반복하고 다음" } ?: "한 번만 하고"
                "$what 추가했어요. $repeat 예정일은 ${due(after)}이에요.${place(added.taskLocation)}"
            }
            ActionKind.ADD_EVENT -> "$what 추가했어요.${place(after.single().event?.location)}"
            ActionKind.UPDATE_EVENT -> "$what ${names(after)}으로 바꿨어요."
            ActionKind.COMPLETE_TASK -> "$what 오늘 한 것으로 표시했어요."
            ActionKind.COMPLETE_EVENT -> "$what 완료한 것으로 표시했어요."
            ActionKind.POSTPONE_TASK -> "$what ${due(after)}로 미뤘어요."
            ActionKind.CHECK_SHOPPING -> "$what 샀다고 표시했어요."
            ActionKind.ADD_TIP, ActionKind.ADD_FAMILY_RECIPE -> "$what 올렸어요. ${detail.audience}"
            ActionKind.UPDATE_TIP, ActionKind.UPDATE_FAMILY_RECIPE -> "$what 고쳤어요. ${detail.audience}"
            ActionKind.SAVE_TIP -> "$what 저장했어요."
            ActionKind.UNSAVE_TIP -> "${what(kind, detail)} 저장을 취소했어요."
            ActionKind.ADD_GUIDE ->
                if (after.isEmpty()) "$what 만들기 시작했어요. 잠시 뒤 노하우에서 볼 수 있어요." else "$what 만들었어요. 노하우에서 볼 수 있어요."
            ActionKind.CHECK_GUIDE_ITEM -> "$what 체크했어요."
            ActionKind.UPDATE_TASK, ActionKind.UPDATE_SHOPPING, ActionKind.UPDATE_PANTRY, ActionKind.UPDATE_BILL ->
                "$what 고쳤어요. 바뀐 값: ${changes(kind, ParsedCommand(detail.command), after)}"
            ActionKind.ADD_BILL -> "$what 추가했어요. ${after.single().bill?.let { "매달 ${it.dayOfMonth}일에 ${won(it.amount)}을 내요." }}"
            ActionKind.PAY_BILL -> "$what 냈다고 표시했어요.${paid(after)}"
            ActionKind.ASK_PARENT -> "${detail.audience}에게 질문을 보냈어요."
            ActionKind.ANSWER_PARENT -> "${detail.audience}에게 답을 보냈어요."
            ActionKind.ADD_POST -> "${detail.audience}에게 소식을 올렸어요."
            ActionKind.UPDATE_POST -> "$what 고쳤어요. ${detail.audience}"
            else -> if (kind.isDelete()) "$what 지웠어요." else "$what 추가했어요."
        }
    }

    fun ask(
        kind: ActionKind,
        detail: ActionDetail,
    ): String {
        detail.device?.let { return askDevice(it.command) }
        val what = whatToDo(kind, detail)
        val command = ParsedCommand(detail.command)
        return when (kind) {
            ActionKind.UPDATE_EVENT -> {
                val changes =
                    listOfNotNull(
                        command.newTitle?.let { "이름 '${short(it)}'" },
                        command.newDate?.let { "날짜 ${date(it)}" },
                        command.newTime?.let { "시작 $it" },
                        command.endTime?.let { "끝 $it" },
                    )
                "$what 바꿀까요? 바꿀 값: ${changes.joinToString()}"
            }
            ActionKind.COMPLETE_TASK -> "$what 오늘 한 것으로 표시할까요?"
            ActionKind.COMPLETE_EVENT -> "$what 완료한 것으로 표시할까요?"
            ActionKind.POSTPONE_TASK -> "$what ${date(requireNotNull(command.newDate))}로 미룰까요?"
            ActionKind.CHECK_SHOPPING -> "$what 샀다고 표시할까요?"
            // 받는 쪽이 글의 뒤를 자를 수 있어 누가 보는지를 내용보다 먼저 적는다.
            ActionKind.ADD_TIP, ActionKind.ADD_FAMILY_RECIPE -> "$what 올릴까요? ${detail.audience} 내용: ${content(command)}"
            ActionKind.UPDATE_TIP, ActionKind.UPDATE_FAMILY_RECIPE -> {
                val changes = listOfNotNull(command.newTitle?.let { "이름 '${full(it)}'" }, content(command)?.let { "내용 $it" })
                "$what 고칠까요? ${detail.audience} 고치면 되돌릴 수 없어요. 바꿀 값: ${changes.joinToString()}"
            }
            ActionKind.UPDATE_POST -> "$what 고칠까요? ${detail.audience} 바꿀 값: 내용 ${content(command)}"
            ActionKind.PAY_BILL -> "$what 냈다고 표시할까요?"
            ActionKind.ASK_PARENT -> "${detail.audience}에게 질문을 보낼까요? 보내면 바로 알림이 가요. 내용: ${content(command)}"
            ActionKind.ANSWER_PARENT -> {
                val question =
                    detail.steps
                        .single()
                        .before
                        ?.name()
                "${detail.audience}의 질문 '$question'에 답을 보낼까요? 보내면 되돌릴 수 없어요. 내용: ${content(command)}"
            }
            ActionKind.ADD_POST -> "${detail.audience}에게 소식을 올릴까요? 올리면 바로 알림이 가요. 내용: ${content(command)}"
            ActionKind.SAVE_TIP -> "$what 저장할까요?"
            ActionKind.UNSAVE_TIP -> "${what(kind, detail)} 저장을 취소할까요?"
            ActionKind.CHECK_GUIDE_ITEM -> "$what 체크할까요?"
            else -> "$what 지울까요?" + if (kind.undoable) "" else " 지우면 되돌릴 수 없어요."
        }
    }

    fun undone(
        kind: ActionKind,
        detail: ActionDetail,
    ): String =
        when (kind) {
            ActionKind.ASK_PARENT -> "${detail.audience}에게 보낸 질문을 지웠어요. 이미 간 알림은 남아요."
            ActionKind.ADD_POST -> "${detail.audience}에게 올린 소식을 지웠어요. 이미 간 알림은 남아요."
            else -> "${what(kind, detail)} ${work(kind)} 되돌렸어요."
        }

    fun canceled(
        kind: ActionKind,
        detail: ActionDetail,
    ): String =
        when (kind) {
            ActionKind.ASK_PARENT, ActionKind.ANSWER_PARENT, ActionKind.ADD_POST -> "${detail.audience}에게 보내지 않기로 했어요."
            else -> detail.device?.let { cancelDevice(it.command) } ?: "${what(kind, detail)} ${work(kind)} 하지 않기로 했어요."
        }

    fun notUndoable(
        kind: ActionKind,
        detail: ActionDetail,
    ): String =
        if (kind == ActionKind.ANSWER_PARENT) {
            "${detail.audience}에게 보낸 답은 되돌릴 수 없어요."
        } else {
            "${what(kind, detail)} ${if (kind.isDelete()) "삭제는" else "변경은"} 되돌릴 수 없어요."
        }

    /** 말로 바꾼 값. 반복을 바꾸면 예정일도 달라져 함께 알린다. */
    private fun changes(
        kind: ActionKind,
        command: ParsedCommand,
        after: List<ActionTarget>,
    ): String {
        val values =
            when (kind) {
                ActionKind.UPDATE_TASK ->
                    listOf(
                        command.repeatDays?.let { "${every(it)} 반복" },
                        command.weekdays?.let { "${every(it)} 반복" },
                        command.newTime?.let { "반복 시각 $it" },
                        (command.repeatDays ?: command.weekdays)?.let { "다음 예정일 ${due(after)}" },
                    )
                ActionKind.UPDATE_BILL ->
                    listOf(command.amount?.let { "금액 ${won(it)}" }, command.dayOfMonth?.let { "매달 ${it}일" })
                else -> listOf(command.quantity?.let { "수량 ${short(it)}" })
            }
        return (listOf(command.newTitle?.let { "이름 '${short(it)}'" }) + values).filterNotNull().joinToString()
    }

    private fun won(amount: Long?): String = "%,d원".format(amount)

    /** 어느 달 것을 냈는지. 여러 개면 적지 않는다. */
    private fun paid(bills: List<ActionTarget>): String {
        val bill = bills.singleOrNull()?.bill ?: return ""
        val paidThrough = bill.paidThrough ?: return ""
        return " ${date(paidThrough)} 납부일이고 다음 납부일은 ${date(nextDueOn(bill.dayOfMonth, today, paidThrough))}이에요."
    }

    /** 남에게 갈 글 전체. 레시피면 재료와 순서도 넣는다. 듣지 못한 내용을 확인하지 않게 자르지 않는다. */
    private fun content(command: ParsedCommand): String? {
        val parts =
            listOfNotNull(
                command.body,
                command.ingredients?.joinToString(prefix = "재료 ") { listOfNotNull(it.name, it.quantity).joinToString(" ") },
                command.steps?.withIndex()?.joinToString(" ", prefix = "순서 ") { (i, step) -> "${i + 1}. $step" },
            )
        return parts.ifEmpty { null }?.joinToString(" / ", transform = ::full)
    }

    private fun what(
        kind: ActionKind,
        detail: ActionDetail,
    ): String {
        val targets = targets(kind, detail)
        // 아직 올리지 않은 글과 만드는 중인 가이드는 말한 이름뿐이다.
        val names = if (targets.isEmpty()) "'${full(detail.command.title.orEmpty())}'" else names(targets)
        return "$names ${label(kind, targets, detail.command)}"
    }

    private fun label(
        kind: ActionKind,
        targets: List<ActionTarget>,
        command: ActionCommand,
    ): String {
        val label = requireNotNull(kind.target).label
        if (kind.target != ActionTargetType.FAMILY_RECIPE) return label
        val kinds = targets.mapNotNull { it.familyRecipe?.kind }.ifEmpty { listOf(ParsedCommand(command).recipeKind()) }
        return when (kinds.distinct().singleOrNull()) {
            FamilyRecipeKind.RECIPE -> "가족 레시피"
            FamilyRecipeKind.TIP -> "가족 팁"
            null -> label
        }
    }

    // 추가한 물건은 이미 있었어도 추가한 뒤의 값으로 말한다.
    private fun targets(
        kind: ActionKind,
        detail: ActionDetail,
    ): List<ActionTarget> = detail.steps.mapNotNull { if (kind == ActionKind.ADD_PANTRY) it.after else it.before ?: it.after }

    /** 목적어. AI가 이 글을 따라 말하므로 목록에서 넣고 빼는 것은 "장보기에서 '우유'를"처럼 말하는 순서로 적는다. */
    private fun whatToDo(
        kind: ActionKind,
        detail: ActionDetail,
    ): String {
        val place =
            when (kind.target) {
                ActionTargetType.SHOPPING -> "장보기"
                ActionTargetType.PANTRY -> "집에 있는 물건"
                else -> return what(kind, detail).let { it + objectParticle(it) }
            }
        val names = names(targets(kind, detail))
        return "$place${if (kind.isAdd()) "에" else "에서"} $names${objectParticle(names)}"
    }

    /** "매주 화요일, 목요일 20:00에", "3일마다". 반복하지 않으면 null이다. */
    private fun repeat(target: ActionTarget): String? {
        val task = target.task ?: return null
        val days = task.weekdays
        val every = if (days.isEmpty()) task.cycleDays?.let(::every) ?: return null else every(days)
        val time = target.taskRepeatTime
        return when {
            time != null -> "$every ${time}에"
            days.isEmpty() -> every
            else -> "${every}에"
        }
    }

    /** 이름이 아니라 따옴표로 감싸지 않는다. */
    private fun place(location: String?): String = location?.let { " 장소: ${full(it)}" }.orEmpty()

    private fun every(weekdays: Collection<DayOfWeek>): String =
        "매주 " + weekdays.sorted().joinToString { it.getDisplayName(TextStyle.FULL, Locale.KOREAN) }

    private fun every(days: Int): String =
        when (days) {
            1 -> "매일"
            7 -> "매주"
            else -> "${days}일마다"
        }

    private fun work(kind: ActionKind): String =
        when (kind) {
            ActionKind.COMPLETE_TASK, ActionKind.COMPLETE_EVENT -> "완료 표시를"
            ActionKind.POSTPONE_TASK -> "미루기를"
            ActionKind.CHECK_SHOPPING -> "구매 표시를"
            ActionKind.PAY_BILL -> "납부 표시를"
            ActionKind.SAVE_TIP -> "저장을"
            ActionKind.UNSAVE_TIP -> "저장 취소를"
            ActionKind.CHECK_GUIDE_ITEM -> "체크를"
            else ->
                when {
                    kind.isDelete() -> "삭제를"
                    kind.name.startsWith("UPDATE_") -> "변경을"
                    else -> "추가를"
                }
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

    /** 한 줄로 펴기만 하고 자르지 않는다. */
    private fun full(text: String): String = toLifeText(text, text.length).orEmpty()
}

private fun excerpt(
    text: String,
    maxLength: Int,
): String = toLifeText(text, maxLength).orEmpty() + if (toLifeText(text, maxLength + 1) == toLifeText(text, maxLength)) "" else "…"

/** 마지막 글자의 받침에 맞는 '을'이나 '를'. 숫자는 한국어로 읽은 소리를 따르고, 그 밖의 글자는 '를'이다. */
fun objectParticle(text: String): String = if (endsClosed(text)) "을" else "를"

/** 마지막 글자의 받침에 맞는 '이'나 '가'. */
fun subjectParticle(text: String): String = if (endsClosed(text)) "이" else "가"

private fun endsClosed(text: String): Boolean {
    val last = text.lastOrNull { it.isLetterOrDigit() } ?: return false
    return if (last in '가'..'힣') (last - '가') % 28 != 0 else last in "013678"
}

fun Instant.toKstTime(): LocalTime = atZone(KST).toLocalTime().truncatedTo(ChronoUnit.MINUTES)
