package com.cklob.momishere.domain.calendar

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Instant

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
)

data class CalendarEventResDto(
    val id: Long,
    val title: String,
    val startAt: Instant,
    val endAt: Instant,
)

fun CalendarEvent.toResDto() =
    CalendarEventResDto(
        id = requireNotNull(id),
        title = title,
        startAt = startAt,
        endAt = endAt,
    )

data class TodayResDto(
    val calendarIntegrated: Boolean,
    val events: List<CalendarEventResDto>,
    val weather: WeatherForecast?,
)
