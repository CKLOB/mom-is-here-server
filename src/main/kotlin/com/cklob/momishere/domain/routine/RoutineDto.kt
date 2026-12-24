package com.cklob.momishere.domain.routine

import com.cklob.momishere.domain.pattern.CycleSource
import com.cklob.momishere.domain.pattern.CycleSuggestionResDto
import com.cklob.momishere.domain.pattern.PatternResDto
import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonSetter
import com.fasterxml.jackson.annotation.Nulls
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

data class CreateRoutineReqDto(
    @field:NotBlank(message = "name은 필수입니다.")
    @field:Size(max = 50, message = "name은 50자 이하여야 합니다.")
    val name: String,
    @field:NotNull(message = "category는 필수입니다.")
    val category: RoutineCategory,
    @Schema(description = "며칠마다 반복할지입니다. initialCycleDays, weekdays, dueOn 중 하나만 보냅니다.")
    @field:Min(1, message = "initialCycleDays는 1 이상이어야 합니다.")
    val initialCycleDays: Int? = null,
    @Schema(description = "반복할 요일입니다. initialCycleDays, weekdays, dueOn 중 하나만 보냅니다.", example = "[\"TUESDAY\", \"FRIDAY\"]")
    @field:Size(min = 1, message = "weekdays는 하나 이상이어야 합니다.")
    @param:JsonSetter(contentNulls = Nulls.FAIL)
    val weekdays: Set<DayOfWeek>? = null,
    @Schema(description = "반복하지 않고 한 번만 할 날짜입니다. initialCycleDays, weekdays, dueOn 중 하나만 보냅니다.", example = "2026-12-24")
    val dueOn: LocalDate? = null,
)

data class UpdateRoutineReqDto(
    @Schema(description = "변경할 이름입니다. 생략하면 유지합니다. 최대 50자.")
    @field:Pattern(regexp = "(?s).*\\S.*", message = "name은 비워 둘 수 없습니다.")
    @field:Size(max = 50, message = "name은 50자 이하여야 합니다.")
    val name: String? = null,
    @Schema(description = "며칠마다 반복할지입니다. 생략하면 유지합니다. weekdays와 함께 보낼 수 없습니다.")
    @field:Min(1, message = "cycleDays는 1 이상이어야 합니다.")
    val cycleDays: Int? = null,
    @Schema(description = "반복할 요일입니다. 생략하면 유지합니다. cycleDays와 함께 보낼 수 없습니다.")
    @field:Size(min = 1, message = "weekdays는 하나 이상이어야 합니다.")
    @param:JsonSetter(contentNulls = Nulls.FAIL)
    val weekdays: Set<DayOfWeek>? = null,
    @Schema(description = "이 루틴의 잔소리를 받을지입니다. 생략하면 유지합니다.")
    val notificationEnabled: Boolean? = null,
)

/** 반복의 시각과 장소. 예전 API의 요청을 바꾸지 않으려고 따로 받는다. null이면 없는 것이다. */
data class RepeatDetail(
    val time: LocalTime?,
    val location: String?,
)

data class AcceptCycleSuggestionReqDto(
    @Schema(description = "회원이 본 제안의 suggestedCycleDays입니다. 그 사이 제안이 바뀌었으면 409로 응답합니다.")
    @field:Min(1, message = "cycleDays는 1 이상이어야 합니다.")
    val cycleDays: Int,
)

data class CompleteRoutineReqDto(
    val completedAt: Instant? = null,
)

data class PostponeRoutineReqDto(
    @field:Min(1, message = "days는 1 이상이어야 합니다.")
    @field:Max(365, message = "days는 365 이하여야 합니다.")
    val days: Int,
)

data class RoutineResDto(
    val id: Long,
    val name: String,
    val category: RoutineCategory,
    @Schema(description = "회원이 정한 주기(일)입니다. 요일 반복이거나 한 번만 할 일이면 null입니다.")
    val cycleDays: Int?,
    val source: CycleSource,
    val lastCompletedAt: Instant?,
    val nextDueAt: Instant?,
    val createdAt: Instant,
    @Schema(description = "반복 요일입니다(월요일부터). 며칠마다 반복하는 루틴이면 빈 배열입니다.")
    val weekdays: List<DayOfWeek> = emptyList(),
    val notificationEnabled: Boolean = true,
    @Schema(description = "완료 기록으로 계산한 실제 주기(일)입니다. 기록이 모자라거나 고르지 않으면 null입니다.")
    val recordedCycleDays: Int? = null,
    @Schema(description = "주기를 바꾸자는 제안입니다. 없으면 null입니다.")
    val cycleSuggestion: CycleSuggestionResDto? = null,
    @Schema(description = "반복하지 않고 한 번만 할 일이면 true입니다. 완료하면 목록에서 빠집니다.")
    val oneTime: Boolean = false,
    /** 예전 API의 응답을 바꾸지 않으려고 [location]과 함께 JSON에는 넣지 않는다. 앱에는 `/v1/schedules`로 준다. */
    @JsonIgnore
    val repeatTime: LocalTime? = null,
    @JsonIgnore
    val location: String? = null,
)

/** 한 번만 할 일을 끝냈는지. 끝낸 일은 다음 예정일이 없다. */
fun RoutineResDto.isFinished(): Boolean = oneTime && nextDueAt == null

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
        weekdays = pattern.weekdays,
        notificationEnabled = pattern.notificationEnabled,
        recordedCycleDays = pattern.recordedCycleDays,
        // 분리수거는 배출일이 정해진 일이라 주기를 바꾸자고 하지 않는다.
        cycleSuggestion = pattern.cycleSuggestion.takeIf { category != RoutineCategory.RECYCLING },
        oneTime = pattern.oneTime,
        repeatTime = pattern.repeatTime,
        location = location,
    )
