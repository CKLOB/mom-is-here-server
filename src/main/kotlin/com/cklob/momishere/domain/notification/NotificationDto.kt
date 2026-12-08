package com.cklob.momishere.domain.notification

import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import java.time.Instant
import java.time.LocalTime

data class RegisterDeviceTokenReqDto(
    @field:NotBlank(message = "token은 필수입니다.")
    val token: String,
    @field:NotNull(message = "platform은 필수입니다.")
    val platform: Platform,
)

data class UpdateNotificationSettingReqDto(
    val enabled: Boolean,
    val intensity: NotificationIntensity,
    val quietHoursStart: LocalTime? = null,
    val quietHoursEnd: LocalTime? = null,
)

data class SnoozeReqDto(
    @field:Min(1, message = "minutes는 1 이상이어야 합니다.")
    val minutes: Int,
)

data class NotificationSettingResDto(
    val enabled: Boolean,
    val intensity: NotificationIntensity,
    val quietHoursStart: LocalTime?,
    val quietHoursEnd: LocalTime?,
    val snoozeUntil: Instant?,
)

fun NotificationSetting.toResDto() =
    NotificationSettingResDto(
        enabled = enabled,
        intensity = intensity,
        quietHoursStart = quietHoursStart,
        quietHoursEnd = quietHoursEnd,
        snoozeUntil = snoozeUntil,
    )
