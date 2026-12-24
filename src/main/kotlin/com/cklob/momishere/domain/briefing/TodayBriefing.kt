package com.cklob.momishere.domain.briefing

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.routine.RoutineResDto
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 브리핑을 맞출 기준이 되는 지금의 루틴·일정과 회원 설정. */
class BriefingSource(
    val today: LocalDate,
    val now: Instant,
    val zone: ZoneId,
    val routines: List<RoutineResDto>,
    todayEvents: List<CalendarEventResDto>,
    val language: MemberLanguage,
    val style: AiStyle,
) {
    private val startOfToday = today.atStartOfDay(zone).toInstant()
    private val startOfTomorrow = today.plusDays(1).atStartOfDay(zone).toInstant()

    val dueRoutines = routines.filter { isDue(it) }

    // 내일 0시에 시작하는 종일 일정은 오늘 일정이 아니다. 완료한 일정은 남은 일이 아니다.
    val events = todayEvents.filter { it.completedAt == null && it.startAt.isBefore(startOfTomorrow) }

    private val upcomingEvents = events.filter { it.endAt.isAfter(now) }

    /** AI 요약을 쓸 때와 지금이 같은지 비교하는 값. 끝난 일정은 빼서, 일정이 끝나면 그 일정을 말하는 요약도 쓰지 않는다. */
    val basis = summaryBasis(dueRoutines, upcomingEvents, language, style)

    private fun isDue(routine: RoutineResDto): Boolean = routine.nextDueAt?.isBefore(startOfTomorrow) == true

    /** 오늘 완료해 더 할 것이 없는 루틴. 완료하지 않고 미루기만 한 루틴은 아니다. */
    fun isDoneToday(routine: RoutineResDto): Boolean = !isDue(routine) && routine.lastCompletedAt?.isBefore(startOfToday) == false

    /** 항목의 원본이 아직 오늘 할 일인지. 원본이 없는 날씨·준비물 항목은 하루 동안 그대로 둔다. */
    fun isCurrent(item: BriefingItem): Boolean =
        when {
            item.routineId != null -> dueRoutines.any { it.id == item.routineId }
            item.sourceType == BriefingSourceType.CALENDAR -> events.any { it.id == item.sourceId }
            item.kind == BriefingItemKind.CONFLICT -> hasConflict(item.title, events)
            else -> true
        }

    /** 요약에서 하라고 말해도 되는 항목인지. */
    fun isRemaining(item: BriefingItem): Boolean =
        (item.status == BriefingStatus.PENDING || item.status == BriefingStatus.MODIFIED) &&
            item.sourceType != BriefingSourceType.WEATHER &&
            isCurrent(item) &&
            (item.sourceType != BriefingSourceType.CALENDAR || upcomingEvents.any { it.id == item.sourceId }) &&
            (item.kind != BriefingItemKind.CONFLICT || hasConflict(item.title, upcomingEvents))

    /** 바뀐 이름·예정일을 항목에 옮긴다. AI가 쓴 근거와 우선순위는 두고 제목만 맞춘다. */
    fun refresh(item: BriefingItem) {
        val routine = dueRoutines.find { it.id == item.routineId }
        if (routine != null) {
            item.title = routine.name
            if (item.sourceType == BriefingSourceType.ROUTINE) {
                val nextDueAt = requireNotNull(routine.nextDueAt)
                item.reason = routineReason(routine.name, nextDueAt, now, language)
                item.priority = routinePriority(nextDueAt, now)
            }
        }
        if (item.sourceType == BriefingSourceType.CALENDAR) {
            events.find { it.id == item.sourceId }?.let {
                item.title = it.title
                item.reason = calendarReason(it.title, language)
            }
        }
    }
}

/** 지금 일정·루틴에 맞춘 오늘치 브리핑. 항목은 우선순위 순이다. */
class TodayBriefing(
    val items: List<BriefingItem>,
    private val record: BriefingSummary?,
    val source: BriefingSource,
) {
    /** 요약을 쓴 뒤 일정·루틴·언어·말투가 바뀌거나 끝내거나 제외한 항목이 있으면 AI 요약을 쓰지 않는다. */
    fun validAiSummary(): String? =
        record?.aiSummary?.takeIf {
            record.basis == source.basis &&
                items.none { it.status == BriefingStatus.ACCEPTED || it.status == BriefingStatus.EXCLUDED }
        }

    fun remainingTitles(): List<String> = items.filter { source.isRemaining(it) }.map { it.title }

    fun hasDoneItem(): Boolean = items.any { it.status == BriefingStatus.ACCEPTED && it.sourceType != BriefingSourceType.WEATHER }
}
