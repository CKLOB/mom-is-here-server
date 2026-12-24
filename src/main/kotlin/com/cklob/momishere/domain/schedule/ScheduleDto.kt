package com.cklob.momishere.domain.schedule

import com.cklob.momishere.domain.routine.RoutineCategory
import com.fasterxml.jackson.annotation.JsonFormat
import com.fasterxml.jackson.annotation.JsonSetter
import com.fasterxml.jackson.annotation.Nulls
import com.fasterxml.jackson.annotation.OptBoolean
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import org.springframework.format.annotation.DateTimeFormat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** 일정이 저장된 곳. id는 이 안에서만 겹치지 않는다. */
enum class ScheduleKind {
    /** calendar_event. 완료할 수 있다. */
    EVENT,

    /** routine_task. 완료하고 미룰 수 있다. */
    REPEAT,
}

enum class ScheduleRepeat { NONE, CYCLE, WEEKDAYS }

data class ScheduleListReqDto(
    @Schema(description = "첫날입니다(한국 시간, 포함).", example = "2026-12-24")
    @field:NotNull(message = "from은 필수입니다.")
    @field:DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    val from: LocalDate? = null,
    @Schema(description = "마지막 날입니다(한국 시간, 포함). from부터 62일까지 조회합니다.", example = "2026-12-31")
    @field:NotNull(message = "to는 필수입니다.")
    @field:DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    val to: LocalDate? = null,
)

data class SaveScheduleReqDto(
    @Schema(description = "제목입니다. 반복하는 일정은 50자까지입니다.")
    @field:NotBlank(message = "title은 필수입니다.")
    @field:Size(max = 100, message = "title은 100자 이하여야 합니다.")
    val title: String,
    @Schema(description = "수정할 때는 반복 여부를 바꿀 수 없습니다. CYCLE과 WEEKDAYS는 서로 바꿀 수 있습니다.")
    val repeat: ScheduleRepeat,
    @Schema(description = "repeat가 NONE이면 필수입니다. 반복하는 일정에는 보낼 수 없습니다.")
    val startAt: Instant? = null,
    @Schema(description = "repeat가 NONE이면 필수입니다. 반복하는 일정에는 보낼 수 없습니다.")
    val endAt: Instant? = null,
    @Schema(description = "종일 일정 여부입니다. startAt은 첫날 0시, endAt은 마지막 날 다음 날 0시로 보냅니다. 반복하는 일정에서는 보지 않습니다.")
    val allDay: Boolean = false,
    @Schema(description = "장소입니다. 수정할 때 생략하면 지웁니다. 한 번만 할 일에는 보낼 수 없습니다.")
    @field:Size(max = 100, message = "location은 100자 이하여야 합니다.")
    val location: String? = null,
    @Schema(description = "며칠마다 반복할지입니다. repeat가 CYCLE일 때만 보냅니다.")
    @field:Min(1, message = "cycleDays는 1 이상이어야 합니다.")
    val cycleDays: Int? = null,
    @Schema(description = "반복할 요일입니다. repeat가 WEEKDAYS일 때만 보냅니다.", example = "[\"TUESDAY\", \"FRIDAY\"]")
    @field:Size(min = 1, message = "weekdays는 하나 이상이어야 합니다.")
    @param:JsonSetter(contentNulls = Nulls.FAIL)
    val weekdays: Set<DayOfWeek>? = null,
    @Schema(description = "반복하는 일정을 추가할 때만 씁니다. 생략하면 OTHER입니다.")
    val category: RoutineCategory? = null,
    @Schema(description = "휴대폰 캘린더 일정을 추가할 때만 씁니다. 연동과 동의가 있어야 하고, 같은 식별자의 일정을 갱신합니다.")
    @field:Size(max = 255, message = "externalId는 255자 이하여야 합니다.")
    val externalId: String? = null,
    @Schema(
        description = "반복하는 일정의 예정 시각(한국 시각)입니다. repeat가 NONE이면 보낼 수 없습니다. 수정할 때 생략하면 지웁니다.",
        example = "20:00",
        type = "string",
    )
    @field:JsonFormat(pattern = "HH:mm", lenient = OptBoolean.FALSE)
    val repeatTime: LocalTime? = null,
)

data class ScheduleResDto(
    @Schema(description = "kind와 함께 써야 하나로 정해집니다. REPEAT이면 루틴 ID입니다.")
    val id: Long,
    val kind: ScheduleKind,
    val title: String,
    @Schema(description = "이 항목을 놓을 날짜(한국 시간)입니다. 여러 날 일정은 시작한 날이고, 조회 기간보다 먼저 시작했으면 기간의 첫날입니다.")
    val date: LocalDate,
    @Schema(description = "시작 시각입니다. REPEAT이면 null이고 repeatTime을 봅니다.")
    val startAt: Instant? = null,
    @Schema(description = "종료 시각입니다. REPEAT이면 null입니다.")
    val endAt: Instant? = null,
    @Schema(description = "종일 여부입니다. REPEAT이면 repeatTime이 있어도 true입니다.")
    val allDay: Boolean,
    val location: String? = null,
    @Schema(description = "kind가 REPEAT인데 NONE이면 예전에 만든 한 번만 할 일입니다.")
    val repeat: ScheduleRepeat,
    val cycleDays: Int? = null,
    @Schema(description = "반복 요일입니다(월요일부터). repeat가 WEEKDAYS가 아니면 null입니다.")
    val weekdays: List<DayOfWeek>? = null,
    @Schema(description = "루틴 분류입니다. EVENT이면 null입니다.")
    val category: RoutineCategory? = null,
    @Schema(description = "date가 오늘이고 오늘 완료했으면 true입니다. EVENT이면 null이고 completedAt을 봅니다.")
    val completedToday: Boolean? = null,
    @Schema(description = "EVENT를 완료한 시각입니다. 완료하지 않았거나 REPEAT이면 null입니다.")
    val completedAt: Instant? = null,
    @Schema(description = "예정일이 지나 오늘로 옮겨 놓은 REPEAT이면 true입니다.")
    val overdue: Boolean = false,
    @Schema(description = "휴대폰 캘린더 일정의 식별자입니다. 있으면 고칠 수 없습니다.")
    val externalId: String? = null,
    @Schema(description = "반복하는 일정의 예정 시각(한국 시각)입니다. 정하지 않았거나 EVENT이면 null입니다.", example = "20:00", type = "string")
    @field:JsonFormat(pattern = "HH:mm")
    val repeatTime: LocalTime? = null,
)

data class ScheduleListResDto(
    @Schema(description = "캘린더 연동과 동의가 모두 있는지입니다. false이면 휴대폰 일정이 빠져 있습니다.")
    val calendarIntegrated: Boolean,
    val schedules: List<ScheduleResDto>,
)
