package com.cklob.momishere.domain.calendar

import com.cklob.momishere.domain.routine.RoutineCategory
import com.fasterxml.jackson.annotation.JsonIgnore
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Instant
import java.time.LocalDate

data class UpdateCalendarSettingReqDto(
    val enabled: Boolean,
    @field:Size(max = 50, message = "regionCode는 50자 이하여야 합니다.")
    val regionCode: String? = null,
)

data class CalendarSettingResDto(
    val enabled: Boolean,
    val regionCode: String?,
)

data class CreateCalendarEventReqDto(
    @field:NotBlank(message = "title은 필수입니다.")
    @field:Size(max = 100, message = "title은 100자 이하여야 합니다.")
    val title: String,
    @field:NotNull(message = "startAt은 필수입니다.")
    val startAt: Instant,
    @field:NotNull(message = "endAt은 필수입니다.")
    val endAt: Instant,
    @Schema(description = "기기 캘린더 일정 식별자. 값이 있으면 같은 회원의 동일 식별자 일정을 갱신(upsert)합니다.")
    @field:Size(max = 255, message = "externalId는 255자 이하여야 합니다.")
    val externalId: String? = null,
    @Schema(description = "종일 일정 여부입니다. startAt은 첫날 0시, endAt은 마지막 날 다음 날 0시로 보냅니다.")
    val allDay: Boolean = false,
    @Schema(description = "직접 적은 일정의 장소입니다. externalId가 있으면 저장하지 않습니다.")
    @field:Size(max = 100, message = "location은 100자 이하여야 합니다.")
    val location: String? = null,
)

data class UpdateCalendarEventReqDto(
    @field:NotBlank(message = "title은 필수입니다.")
    @field:Size(max = 100, message = "title은 100자 이하여야 합니다.")
    val title: String,
    @field:NotNull(message = "startAt은 필수입니다.")
    val startAt: Instant,
    @field:NotNull(message = "endAt은 필수입니다.")
    val endAt: Instant,
    @Schema(description = "종일 일정 여부입니다. 생략하면 false로 바꿉니다.")
    val allDay: Boolean = false,
    @Schema(description = "장소입니다. 생략하면 지웁니다.")
    @field:Size(max = 100, message = "location은 100자 이하여야 합니다.")
    val location: String? = null,
)

data class CalendarEventResDto(
    val id: Long,
    val title: String,
    val startAt: Instant,
    val endAt: Instant,
    val externalId: String? = null,
    val allDay: Boolean = false,
    val location: String? = null,
    @Schema(description = "일정의 출처입니다. DEVICE는 연동을 끄면 지우고 MANUAL은 남깁니다.")
    val source: CalendarEventSource = CalendarEventSource.DEVICE,
    /** 예전 API의 응답을 바꾸지 않으려고 JSON에는 넣지 않는다. 앱에는 `/v1/schedules`로 준다. */
    @JsonIgnore
    val completedAt: Instant? = null,
)

fun CalendarEvent.toResDto() =
    CalendarEventResDto(
        id = requireNotNull(id),
        title = title,
        startAt = startAt,
        endAt = endAt,
        externalId = externalId,
        allDay = allDay,
        location = location,
        source = source,
        completedAt = completedAt,
    )

data class TodayResDto(
    val calendarIntegrated: Boolean,
    val events: List<CalendarEventResDto>,
    val weather: WeatherForecast?,
)

data class UpcomingEventsResDto(
    /** AI에 알릴 연동 여부. false면 AI가 일정을 볼 수 없다고 답한다. 연동하지 않았어도 직접 적은 일정을 쓰면 null이다. */
    val calendarIntegrated: Boolean?,
    val events: List<CalendarEventResDto>,
)

data class CalendarMonthReqDto(
    @Schema(description = "조회할 연도입니다.", example = "2026")
    @field:NotNull(message = "year는 필수입니다.")
    val year: Int? = null,
    @Schema(description = "조회할 월(1~12)입니다.", example = "12")
    @field:NotNull(message = "month는 필수입니다.")
    @field:Min(1, message = "month는 1 이상 12 이하여야 합니다.")
    @field:Max(12, message = "month는 1 이상 12 이하여야 합니다.")
    val month: Int? = null,
)

data class CalendarChoreResDto(
    val routineId: Long,
    val title: String,
    @Schema(description = "주기 기반 집안일 예정일(yyyy-MM-dd)입니다.")
    val dueDate: LocalDate,
    val cycleDays: Int?,
    val category: RoutineCategory,
)

data class CalendarDayResDto(
    @Schema(description = "날짜(yyyy-MM-dd)입니다.")
    val date: LocalDate,
    val events: List<CalendarEventResDto>,
    val chores: List<CalendarChoreResDto>,
)

data class CalendarMonthResDto(
    val year: Int,
    val month: Int,
    val calendarIntegrated: Boolean,
    val days: List<CalendarDayResDto>,
)

data class WeatherRegionResDto(
    @Schema(description = "날씨 조회 및 설정(regionCode)에 전달할 지역 코드입니다.", example = "서울 마포구")
    val code: String,
    @Schema(description = "광역 시·도 이름입니다.", example = "서울")
    val sido: String,
    @Schema(description = "시·군·구 이름(시·도 대표 지역은 '전체')입니다.", example = "마포구")
    val name: String,
)
