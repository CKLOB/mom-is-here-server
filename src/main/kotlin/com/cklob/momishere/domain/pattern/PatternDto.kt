package com.cklob.momishere.domain.pattern

import com.fasterxml.jackson.annotation.JsonIgnore
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Min
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

data class RecordCompletionReqDto(
    val completedAt: Instant? = null,
)

data class SetUserCycleReqDto(
    @field:Min(1, message = "cycleDays는 1 이상이어야 합니다.")
    val cycleDays: Int,
)

data class PatternResDto(
    val activityKey: String,
    val cycleDays: Int?,
    val source: CycleSource,
    val lastCompletedAt: Instant?,
    val nextDueAt: Instant?,
    val weekdays: List<DayOfWeek> = emptyList(),
    val notificationEnabled: Boolean = true,
    val recordedCycleDays: Int? = null,
    /** 분류에 따라 제안하지 않는 활동이 있어 루틴 응답에서만 내려준다. */
    @get:JsonIgnore
    val cycleSuggestion: CycleSuggestionResDto? = null,
    /** 최근 완료 시각. 생활 패턴 분석에서만 쓴다. */
    @get:JsonIgnore
    val recentCompletedAt: List<Instant> = emptyList(),
    /** 미룬 기록 요약. 분석을 껐으면 null이고, 생활 패턴 분석에서만 쓴다. */
    @get:JsonIgnore
    val postponement: PostponementSummary? = null,
    /** 한 번만 할 일인지. 루틴 응답에서만 내려준다. */
    @get:JsonIgnore
    val oneTime: Boolean = false,
    /** 회원이 정한 예정 시각. 앱에는 `/v1/schedules`로만 준다. */
    @get:JsonIgnore
    val repeatTime: LocalTime? = null,
)

data class CycleSuggestionResDto(
    @Schema(description = "지금 주기(일)입니다.")
    val currentCycleDays: Int,
    @Schema(description = "완료 기록으로 계산해 제안하는 주기(일)입니다. 수락할 때 그대로 보냅니다.")
    val suggestedCycleDays: Int,
    @Schema(description = "제안의 근거로 쓴 완료 간격 수입니다.")
    val intervalCount: Int,
)

/** [recentCompletedAt]은 이 활동의 최근 완료 시각이다. [postponements]가 null이면 분석을 끈 회원이라 기록으로 계산한 값을 비운다. */
fun ActivityPattern.toResDto(
    recentCompletedAt: List<Instant>,
    postponements: List<ActivityPostponement>?,
    now: Instant,
    zone: ZoneId,
) = PatternResDto(
    activityKey = activityKey,
    cycleDays = cycleDays,
    source = source,
    lastCompletedAt = lastCompletedAt,
    nextDueAt = nextDueAt,
    weekdays = weekdays.orEmpty().sorted(),
    notificationEnabled = notificationEnabled,
    recordedCycleDays = postponements?.let { calculateRecordedCycle(recentCompletedAt, zone)?.cycleDays },
    cycleSuggestion = postponements?.let { suggestCycle(this, recentCompletedAt, zone) },
    recentCompletedAt = recentCompletedAt,
    postponement = postponements?.let { summarizePostponements(this, it, recentCompletedAt, now, zone) },
    oneTime = isOneTime(),
    repeatTime = repeatTime,
)
