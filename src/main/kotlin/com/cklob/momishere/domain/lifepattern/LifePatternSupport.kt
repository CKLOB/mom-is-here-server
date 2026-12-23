package com.cklob.momishere.domain.lifepattern

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.pattern.MIN_POSTPONE_COUNT
import com.cklob.momishere.domain.pattern.PostponementSummary
import com.cklob.momishere.domain.routine.RoutineCategory
import com.cklob.momishere.domain.routine.RoutineRecord
import com.cklob.momishere.domain.shopping.RepurchaseCandidate
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** 요일·시간대를 판단하는 데 필요한 최소 완료 수. */
const val MIN_HABIT_RECORDS = 4

/** 완료 중 이 비율 이상이 몰려 있어야 주로 하는 요일·시간대로 본다. */
const val MIN_HABIT_SHARE = 0.6

/** 하루 일정이 이만큼 있으면 바쁜 날로 본다. */
const val BUSY_EVENT_COUNT = 3

private const val HOURS_PER_TIME_OF_DAY = 6

data class EventCounts(
    val today: Int,
    val tomorrow: Int,
)

/** 종일 일정(0시 시작)은 기념일처럼 시간을 쓰지 않는 것이 많아 세지 않는다. */
fun countTimedEvents(
    startTimes: List<Instant>,
    today: LocalDate,
    zone: ZoneId,
): EventCounts {
    val dates =
        startTimes
            .map { it.atZone(zone) }
            .filter { it.toLocalTime() != LocalTime.MIDNIGHT }
            .map { it.toLocalDate() }
    return EventCounts(today = dates.count { it == today }, tomorrow = dates.count { it == today.plusDays(1) })
}

/** 요일과 시간대가 함께 몰려 있으면 둘 다, 아니면 몰려 있는 하나만 알려준다. */
fun analyzeHabit(
    name: String,
    completedAt: List<Instant>,
    zone: ZoneId,
    language: MemberLanguage,
): HabitResDto {
    val slots =
        completedAt
            .map { it.atZone(zone) }
            .sorted()
            .distinctBy { it.toLocalDate() }
            .map { it.dayOfWeek to TimeOfDay.entries[it.hour / HOURS_PER_TIME_OF_DAY] }
    if (slots.size < MIN_HABIT_RECORDS) {
        return HabitResDto(
            status = AnalysisStatus.NOT_ENOUGH_RECORDS,
            recordCount = slots.size,
            requiredCount = MIN_HABIT_RECORDS,
            message = habitNeedsMoreMessage(MIN_HABIT_RECORDS - slots.size, language),
        )
    }
    val both = mostCommon(slots)
    val weekday = if (both == null) mostCommon(slots.map { it.first }) else null
    val timeOfDay = if (both == null && weekday == null) mostCommon(slots.map { it.second }) else null
    val matchCount =
        both?.second ?: weekday?.second ?: timeOfDay?.second
            ?: return HabitResDto(AnalysisStatus.NO_CLEAR_PATTERN, slots.size, MIN_HABIT_RECORDS)
    val usualWeekday = both?.first?.first ?: weekday?.first
    val usualTime = both?.first?.second ?: timeOfDay?.first
    return HabitResDto(
        status = AnalysisStatus.READY,
        recordCount = slots.size,
        requiredCount = MIN_HABIT_RECORDS,
        weekday = usualWeekday,
        timeOfDay = usualTime,
        matchCount = matchCount,
        message = habitMessage(name, usualWeekday, usualTime, language),
    )
}

private fun <T> mostCommon(values: List<T>): Pair<T, Int>? =
    values
        .groupingBy { it }
        .eachCount()
        .maxBy { it.value }
        .toPair()
        .takeIf { it.second.toDouble() / values.size >= MIN_HABIT_SHARE }

fun analyzePostponement(
    name: String,
    summary: PostponementSummary?,
    language: MemberLanguage,
): PostponementResDto {
    val postponeCount = summary?.postponeCount ?: 0
    val completionCount = summary?.completionCount ?: 0
    val status =
        when {
            summary?.frequent == true -> AnalysisStatus.READY
            postponeCount + completionCount < MIN_POSTPONE_COUNT -> AnalysisStatus.NOT_ENOUGH_RECORDS
            else -> AnalysisStatus.NO_CLEAR_PATTERN
        }
    return PostponementResDto(
        status = status,
        postponeCount = postponeCount,
        completionCount = completionCount,
        requiredCount = MIN_POSTPONE_COUNT,
        message = if (status == AnalysisStatus.READY) postponementMessage(name, postponeCount, language) else null,
    )
}

/**
 * 내일이 바쁘고 오늘은 그보다 한가하면 내일 할 루틴 하나를 오늘 하자고 제안한다.
 * 분리수거와 요일 반복은 날짜가 정해진 일이고, 매일 하는 일과 오늘 한 일은 당길 이유가 없어 뺀다.
 */
fun suggestBusyDay(
    records: List<RoutineRecord>,
    events: EventCounts,
    today: LocalDate,
    zone: ZoneId,
    language: MemberLanguage,
): LifeSuggestionResDto? {
    if (events.tomorrow < BUSY_EVENT_COUNT || events.today >= events.tomorrow) return null
    val routine =
        records
            .filter { record -> record.completedAt.none { it.atZone(zone).toLocalDate() == today } }
            .map { it.routine }
            .filter { it.category != RoutineCategory.RECYCLING && (it.cycleDays ?: 0) > 1 }
            .filter { it.nextDueAt?.atZone(zone)?.toLocalDate() == today.plusDays(1) }
            .minWithOrNull(compareBy({ it.nextDueAt }, { it.id }))
            ?: return null
    return LifeSuggestionResDto(
        type = LifeSuggestionType.BUSY_DAY,
        routineId = routine.id,
        routineName = routine.name,
        message = busyDayMessage(routine.name, events.tomorrow, language),
        reason = busyDayReason(events.tomorrow, language),
        recordCount = events.tomorrow,
    )
}

/** 완료 기록으로 만든 제안을 먼저, 그다음 자주 미루는 일을 본다. 여럿이면 근거가 많은 루틴 하나만 고른다. */
fun suggestCycleChange(
    records: List<RoutineRecord>,
    language: MemberLanguage,
): LifeSuggestionResDto? {
    records
        .mapNotNull { record -> record.routine.cycleSuggestion?.let { record.routine to it } }
        .maxByOrNull { (_, suggestion) -> suggestion.intervalCount }
        ?.let { (routine, suggestion) ->
            val completionCount = suggestion.intervalCount + 1
            return LifeSuggestionResDto(
                type = LifeSuggestionType.CYCLE,
                routineId = routine.id,
                routineName = routine.name,
                message = cycleMessage(routine.name, suggestion.suggestedCycleDays, language),
                reason = cycleReason(completionCount, language),
                recordCount = completionCount,
                currentCycleDays = suggestion.currentCycleDays,
                suggestedCycleDays = suggestion.suggestedCycleDays,
            )
        }
    val record = records.filter { it.postponement?.suggestedCycleDays != null }.maxByOrNull { it.postponement?.postponeCount ?: 0 }
    val postponement = record?.postponement ?: return null
    val current = record.routine.cycleDays ?: return null
    val suggested = postponement.suggestedCycleDays ?: return null
    return LifeSuggestionResDto(
        type = LifeSuggestionType.POSTPONE,
        routineId = record.routine.id,
        routineName = record.routine.name,
        message = postponeSuggestionMessage(record.routine.name, current, suggested, language),
        reason = postponeReason(postponement.postponeCount, language),
        recordCount = postponement.postponeCount,
        currentCycleDays = current,
        suggestedCycleDays = suggested,
    )
}

/** 후보는 근거가 많은 순서라 첫 번째 물품 하나만 고른다. */
fun suggestRepurchase(
    candidates: List<RepurchaseCandidate>,
    language: MemberLanguage,
): LifeSuggestionResDto? =
    candidates.firstOrNull()?.let {
        LifeSuggestionResDto(
            type = LifeSuggestionType.REPURCHASE,
            message = repurchaseMessage(it.name, it.daysSincePurchase, language),
            reason = repurchaseReason(it.purchaseCount, it.cycleDays, language),
            recordCount = it.purchaseCount,
            purchaseId = it.purchaseId,
            itemName = it.name,
        )
    }

/** 지난주보다 적으면 견주지 않고 한 일만 말한다. */
fun weeklySummaryMessage(
    count: Int,
    lastWeekCount: Int,
    language: MemberLanguage,
): String {
    val more = (count - lastWeekCount).takeIf { lastWeekCount > 0 && it > 0 }
    return when (language) {
        MemberLanguage.KO ->
            when {
                count == 0 -> "이번 주 기록은 아직 없어요. 집안일을 완료하면 여기에 모아 드릴게요."
                more != null -> "이번 주에 집안일을 ${count}번 했어요. 지난주 이맘때보다 ${more}번 많아요."
                else -> "이번 주에 집안일을 ${count}번 했어요."
            }
        MemberLanguage.EN ->
            when {
                count == 0 -> "No records yet this week. Chores you finish will show up here."
                more != null -> "Chores done this week: $count. That's $more more than this time last week."
                else -> "Chores done this week: $count."
            }
        MemberLanguage.JA ->
            when {
                count == 0 -> "今週の記録はまだありません。家事を完了すると、ここにまとめます。"
                more != null -> "今週の家事は${count}回です。先週の今ごろより${more}回多いです。"
                else -> "今週の家事は${count}回です。"
            }
    }
}

private fun habitNeedsMoreMessage(
    remaining: Int,
    language: MemberLanguage,
): String =
    when (language) {
        MemberLanguage.KO -> "기록이 ${remaining}번 더 쌓이면 주로 하는 때를 알려 드릴게요."
        MemberLanguage.EN -> "$remaining more record(s) and we can show when you usually do this."
        MemberLanguage.JA -> "あと${remaining}回記録がたまると、よくする曜日や時間帯をお知らせします。"
    }

private fun habitMessage(
    name: String,
    weekday: DayOfWeek?,
    timeOfDay: TimeOfDay?,
    language: MemberLanguage,
): String {
    val time = timeOfDay?.let { timeOfDayLabel(it, language) }
    return when (language) {
        MemberLanguage.KO -> "$name, 주로 ${listOfNotNull(weekday?.label(Locale.KOREAN), time).joinToString(" ")}에 해요."
        MemberLanguage.EN -> "$name: usually ${listOfNotNull(weekday?.let { "on ${it.label(Locale.ENGLISH)}" }, time).joinToString(" ")}."
        MemberLanguage.JA -> "$name、たいてい${listOfNotNull(weekday?.label(Locale.JAPANESE), time).joinToString("の")}にしています。"
    }
}

private fun DayOfWeek.label(locale: Locale): String = getDisplayName(TextStyle.FULL, locale)

private fun timeOfDayLabel(
    timeOfDay: TimeOfDay,
    language: MemberLanguage,
): String =
    when (language) {
        MemberLanguage.KO ->
            when (timeOfDay) {
                TimeOfDay.DAWN -> "새벽"
                TimeOfDay.MORNING -> "오전"
                TimeOfDay.AFTERNOON -> "오후"
                TimeOfDay.EVENING -> "저녁"
            }
        MemberLanguage.EN ->
            when (timeOfDay) {
                TimeOfDay.DAWN -> "before dawn"
                TimeOfDay.MORNING -> "in the morning"
                TimeOfDay.AFTERNOON -> "in the afternoon"
                TimeOfDay.EVENING -> "in the evening"
            }
        MemberLanguage.JA ->
            when (timeOfDay) {
                TimeOfDay.DAWN -> "早朝"
                TimeOfDay.MORNING -> "午前"
                TimeOfDay.AFTERNOON -> "午後"
                TimeOfDay.EVENING -> "夜"
            }
    }

private fun postponementMessage(
    name: String,
    postponeCount: Int,
    language: MemberLanguage,
): String =
    when (language) {
        MemberLanguage.KO -> "$name, 최근 ${postponeCount}번은 다른 날로 옮겼어요."
        MemberLanguage.EN -> "$name: moved to another day $postponeCount times recently."
        MemberLanguage.JA -> "$name、最近${postponeCount}回は別の日に移しました。"
    }

private fun busyDayMessage(
    name: String,
    eventCount: Int,
    language: MemberLanguage,
): String =
    when (language) {
        MemberLanguage.KO -> "내일 일정이 ${eventCount}개예요. $name, 오늘 할까요?"
        MemberLanguage.EN -> "You have $eventCount events tomorrow. How about doing this today: $name?"
        MemberLanguage.JA -> "明日は予定が${eventCount}件あります。$name、今日しませんか？"
    }

private fun busyDayReason(
    eventCount: Int,
    language: MemberLanguage,
): String =
    when (language) {
        MemberLanguage.KO -> "내일 캘린더 일정 ${eventCount}개 기준이에요."
        MemberLanguage.EN -> "Based on $eventCount calendar events tomorrow."
        MemberLanguage.JA -> "明日のカレンダーの予定${eventCount}件をもとにしています。"
    }

private fun cycleMessage(
    name: String,
    suggestedCycleDays: Int,
    language: MemberLanguage,
): String =
    when (language) {
        MemberLanguage.KO -> "$name, 요즘 ${suggestedCycleDays}일마다 하고 있어요. 주기를 ${suggestedCycleDays}일로 바꿀까요?"
        MemberLanguage.EN -> "$name: lately about every $suggestedCycleDays day(s). Change the cycle to $suggestedCycleDays day(s)?"
        MemberLanguage.JA -> "$name、最近は${suggestedCycleDays}日ごとにしています。周期を${suggestedCycleDays}日に変えますか？"
    }

private fun cycleReason(
    completionCount: Int,
    language: MemberLanguage,
): String =
    when (language) {
        MemberLanguage.KO -> "최근 완료 ${completionCount}번 기준이에요."
        MemberLanguage.EN -> "Based on your last $completionCount completions."
        MemberLanguage.JA -> "最近の完了${completionCount}回をもとにしています。"
    }

private fun postponeSuggestionMessage(
    name: String,
    currentCycleDays: Int,
    suggestedCycleDays: Int,
    language: MemberLanguage,
): String =
    when (language) {
        MemberLanguage.KO -> "$name, ${currentCycleDays}일마다는 조금 빠듯할 수 있어요. 주기를 ${suggestedCycleDays}일로 늘릴까요?"
        MemberLanguage.EN -> "$name: every $currentCycleDays day(s) may be a bit tight. Make it every $suggestedCycleDays days?"
        MemberLanguage.JA -> "$name、${currentCycleDays}日ごとは少し忙しいかもしれません。周期を${suggestedCycleDays}日に延ばしますか？"
    }

private fun postponeReason(
    postponeCount: Int,
    language: MemberLanguage,
): String =
    when (language) {
        MemberLanguage.KO -> "최근 다른 날로 옮긴 ${postponeCount}번 기준이에요."
        MemberLanguage.EN -> "Based on $postponeCount recent times you moved it to another day."
        MemberLanguage.JA -> "最近別の日に移した${postponeCount}回をもとにしています。"
    }

private fun repurchaseMessage(
    name: String,
    daysSincePurchase: Int,
    language: MemberLanguage,
): String =
    when (language) {
        MemberLanguage.KO -> "$name, 산 지 ${daysSincePurchase}일 됐어요. 장보기에 넣을까요?"
        MemberLanguage.EN -> "$name: last bought $daysSincePurchase day(s) ago. Add it to your shopping list?"
        MemberLanguage.JA -> "$name、前に買ってから${daysSincePurchase}日たちました。買い物リストに入れますか？"
    }

private fun repurchaseReason(
    purchaseCount: Int,
    cycleDays: Int,
    language: MemberLanguage,
): String =
    when (language) {
        MemberLanguage.KO -> "최근 구매 ${purchaseCount}번 기준이에요. 보통 ${cycleDays}일마다 샀어요."
        MemberLanguage.EN -> "Based on your last $purchaseCount purchases, usually $cycleDays day(s) apart."
        MemberLanguage.JA -> "最近の購入${purchaseCount}回をもとにしています。だいたい${cycleDays}日ごとに買っています。"
    }
