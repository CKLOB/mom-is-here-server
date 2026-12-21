package com.cklob.momishere.domain.checkincall

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotNull
import java.time.Instant
import java.time.LocalTime

data class UpdateCheckInCallSettingReqDto(
    @Schema(description = "안부 전화 기능 켜기/끄기 여부입니다.")
    @field:NotNull(message = "enabled는 필수입니다.")
    val enabled: Boolean?,
    @Schema(description = "발신 주기입니다. DAILY(매일), EVERY_OTHER_DAY(이틀), WEEKLY(주 1회).")
    @field:NotNull(message = "frequency는 필수입니다.")
    val frequency: CheckInCallFrequency?,
    @Schema(description = "선호 시간대 시작 시각입니다. preferredWindowEnd보다 빨라야 합니다.", example = "10:00:00")
    @field:NotNull(message = "preferredWindowStart는 필수입니다.")
    val preferredWindowStart: LocalTime?,
    @Schema(description = "선호 시간대 종료 시각입니다.", example = "20:00:00")
    @field:NotNull(message = "preferredWindowEnd는 필수입니다.")
    val preferredWindowEnd: LocalTime?,
    @Schema(description = "방해 금지 시작 시각(선택)입니다. quietHoursEnd와 함께 지정해야 합니다.", example = "22:00:00")
    val quietHoursStart: LocalTime? = null,
    @Schema(description = "방해 금지 종료 시각(선택)입니다. 시작보다 빠르면 자정을 넘기는 구간으로 봅니다.", example = "07:00:00")
    val quietHoursEnd: LocalTime? = null,
    @Schema(description = "안부 전화 미루기 종료 시각(UTC, 선택)입니다. 이 시각 이전에는 발신하지 않습니다.")
    val snoozeUntil: Instant? = null,
)

data class CheckInCallSettingResDto(
    val enabled: Boolean,
    val frequency: CheckInCallFrequency,
    val preferredWindowStart: LocalTime,
    val preferredWindowEnd: LocalTime,
    val quietHoursStart: LocalTime?,
    val quietHoursEnd: LocalTime?,
    val snoozeUntil: Instant?,
)

data class CheckInCallResDto(
    val id: Long,
    val status: CheckInCallStatus,
    val scheduledAt: Instant,
    val aiCallId: Long?,
    val respondedAt: Instant?,
)

fun CheckInCallSetting.toResDto() =
    CheckInCallSettingResDto(
        enabled = enabled,
        frequency = frequency,
        preferredWindowStart = preferredWindowStart,
        preferredWindowEnd = preferredWindowEnd,
        quietHoursStart = quietHoursStart,
        quietHoursEnd = quietHoursEnd,
        snoozeUntil = snoozeUntil,
    )

fun CheckInCall.toResDto() =
    CheckInCallResDto(
        id = requireNotNull(id) { "CheckInCall id가 없습니다." },
        status = status,
        scheduledAt = scheduledAt,
        aiCallId = aiCallId,
        respondedAt = respondedAt,
    )
