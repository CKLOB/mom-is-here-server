package com.cklob.momishere.domain.pattern

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

interface PatternService {
    /** 완료를 기록하고, 추정 주기와 다음 예정일을 갱신한다. */
    fun recordCompletion(
        memberId: Long,
        activityKey: String,
        completedAt: Instant,
    ): PatternResDto

    /** 사용자가 주기를 직접 정한다. 이후 완료 기록은 다음 예정일만 밀고 주기는 바꾸지 않는다. */
    fun setUserCycle(
        memberId: Long,
        activityKey: String,
        cycleDays: Int,
    ): PatternResDto

    /** 정한 요일마다 반복한다. 주기(일)는 비우고 다음 예정일은 가장 가까운 요일로 잡는다. */
    fun setWeekdays(
        memberId: Long,
        activityKey: String,
        weekdays: Set<DayOfWeek>,
    ): PatternResDto

    /** 반복하지 않고 [dueOn]에 한 번만 한다. 완료하면 다음 예정일이 없어진다. */
    fun setOnce(
        memberId: Long,
        activityKey: String,
        dueOn: LocalDate,
    ): PatternResDto

    /** 예정 시각을 정하거나(null이면) 지운다. 다음 예정일의 날짜는 그대로다. */
    fun setRepeatTime(
        memberId: Long,
        activityKey: String,
        repeatTime: LocalTime?,
    ): PatternResDto

    /** 이 활동의 잔소리를 켜고 끈다. 예정일은 그대로다. */
    fun setNotificationEnabled(
        memberId: Long,
        activityKey: String,
        enabled: Boolean,
    ): PatternResDto

    /** 주기 제안을 거절한다. 새 완료 기록이 충분히 쌓일 때까지 다시 제안하지 않는다. */
    fun rejectCycleSuggestion(
        memberId: Long,
        activityKey: String,
    ): PatternResDto

    fun getPattern(
        memberId: Long,
        activityKey: String,
    ): PatternResDto

    /** 여러 활동의 패턴을 한 번에 조회한다. 패턴이 없는 활동도 [getPattern]과 같은 기본값으로 담는다. */
    fun getPatterns(
        memberId: Long,
        activityKeys: Collection<String>,
    ): Map<String, PatternResDto>

    /** 완료로 치지 않고 다음 예정일만 뒤로 미룬다. 이미 밀린 예정일은 지금부터 센다. 분석을 켠 회원이면 미룬 기록을 남긴다. */
    fun postpone(
        memberId: Long,
        activityKey: String,
        days: Int,
    ): PatternResDto

    /** 다음 예정일을 [days]일 앞당긴다. 예정일이 없으면 그대로 둔다. */
    fun advance(
        memberId: Long,
        activityKey: String,
        days: Int,
    ): PatternResDto

    /** activityKey를 더는 쓰지 않을 때(예: 루틴 삭제) 추정 상태와 미룬 기록을 지운다. */
    fun deletePattern(
        memberId: Long,
        activityKey: String,
    )

    /** [deletePattern]으로 지운 활동을 새 [activityKey]로 되살린다. 완료 기록은 옮겨 오고 미룬 기록은 돌아오지 않는다. */
    fun restorePattern(
        memberId: Long,
        activityKey: String,
        deleted: PatternResDto,
    ): PatternResDto

    /** 방금 한 완료나 미루기 한 번의 기록을 지우고 마지막 완료와 예정일을 되돌린다. 미룬 기록은 [changedAt]부터의 것을 지운다. */
    fun restoreSchedule(
        memberId: Long,
        activityKey: String,
        lastCompletedAt: Instant?,
        nextDueAt: Instant?,
        changedAt: Instant,
    ): PatternResDto

    /** 반복, 시각, 마지막 완료, 예정일을 [before]의 값으로 되돌린다. */
    fun restoreRepeat(
        memberId: Long,
        before: PatternResDto,
    ): PatternResDto

    /** 두 시각 사이의 완료 기록을 돌려준다. */
    fun listCompletions(
        memberId: Long,
        from: Instant,
        to: Instant,
    ): List<CompletedActivity>

    /** 기록으로 생활 패턴을 분석할지 정한다. 끄면 분석에만 쓰던 미룬 기록을 지운다. */
    fun setAnalysisEnabled(
        memberId: Long,
        enabled: Boolean,
    )
}

data class CompletedActivity(
    val activityKey: String,
    val completedAt: Instant,
)
