package com.cklob.momishere.domain.pattern

import jakarta.validation.constraints.Min
import java.time.Instant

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
)

fun ActivityPattern.toResDto() =
    PatternResDto(
        activityKey = activityKey,
        cycleDays = cycleDays,
        source = source,
        lastCompletedAt = lastCompletedAt,
        nextDueAt = nextDueAt,
    )
