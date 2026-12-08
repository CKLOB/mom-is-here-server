package com.cklob.momishere.domain.routine

import com.cklob.momishere.domain.pattern.CycleSource
import com.cklob.momishere.domain.pattern.PatternResDto
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Instant

data class CreateRoutineReqDto(
    @field:NotBlank(message = "name은 필수입니다.")
    @field:Size(max = 50, message = "name은 50자 이하여야 합니다.")
    val name: String,
    @field:NotNull(message = "category는 필수입니다.")
    val category: RoutineCategory,
    @field:Min(1, message = "initialCycleDays는 1 이상이어야 합니다.")
    val initialCycleDays: Int,
)

data class CompleteRoutineReqDto(
    val completedAt: Instant? = null,
)

data class PostponeRoutineReqDto(
    @field:Min(1, message = "days는 1 이상이어야 합니다.")
    val days: Int,
)

data class RoutineResDto(
    val id: Long,
    val name: String,
    val category: RoutineCategory,
    val cycleDays: Int?,
    val source: CycleSource,
    val lastCompletedAt: Instant?,
    val nextDueAt: Instant?,
    val createdAt: Instant,
)

fun RoutineTask.toResDto(pattern: PatternResDto) =
    RoutineResDto(
        id = requireNotNull(id),
        name = name,
        category = category,
        cycleDays = pattern.cycleDays,
        source = pattern.source,
        lastCompletedAt = pattern.lastCompletedAt,
        nextDueAt = pattern.nextDueAt,
        createdAt = createdAt,
    )
