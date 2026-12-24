package com.cklob.momishere.domain.notification

import jakarta.validation.constraints.Max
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

data class DeleteDeviceTokenReqDto(
    @field:NotBlank(message = "token은 필수입니다.")
    val token: String,
)

data class UpdateNotificationSettingReqDto(
    val enabled: Boolean,
    val intensity: NotificationIntensity,
    val quietHoursStart: LocalTime? = null,
    val quietHoursEnd: LocalTime? = null,
    val careEnabled: Boolean? = null,
    val familyEnabled: Boolean? = null,
    val eventReminderEnabled: Boolean? = null,
    val wakeUpProposalEnabled: Boolean? = null,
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
    val careEnabled: Boolean,
    val familyEnabled: Boolean,
    val eventReminderEnabled: Boolean,
    val wakeUpProposalEnabled: Boolean,
)

fun NotificationSetting.toResDto() =
    NotificationSettingResDto(
        enabled = enabled,
        intensity = intensity,
        quietHoursStart = effectiveQuietHoursStart,
        quietHoursEnd = effectiveQuietHoursEnd,
        snoozeUntil = snoozeUntil,
        careEnabled = careEnabled,
        familyEnabled = familyEnabled,
        eventReminderEnabled = eventReminderEnabled,
        wakeUpProposalEnabled = wakeUpProposalEnabled,
    )

data class QueryNotificationHistoryReqDto(
    @field:Min(1, message = "cursor는 1 이상이어야 합니다.")
    val cursor: Long? = null,
    @field:Min(1, message = "size는 1 이상이어야 합니다.")
    @field:Max(100, message = "size는 100 이하여야 합니다.")
    val size: Int = 20,
)

data class NotificationHistoryResDto(
    val id: Long,
    val kind: NotificationKind,
    val title: String,
    val body: String,
    val deepLink: String?,
    val readAt: Instant?,
    val createdAt: Instant,
)

data class NotificationHistoryListResDto(
    val items: List<NotificationHistoryResDto>,
    val nextCursor: Long?,
    val hasNext: Boolean,
)

data class UnreadNotificationCountResDto(
    val unreadCount: Long,
)

data class ReadAllNotificationsResDto(
    val updatedCount: Int,
)

fun NotificationHistory.toResDto() =
    NotificationHistoryResDto(
        id = requireNotNull(id) { "NotificationHistory id가 없습니다." },
        kind = kind,
        title = title,
        body = body,
        deepLink = deepLink,
        readAt = readAt,
        createdAt = createdAt,
    )

/** 이력을 저장한 뒤 보낼 푸시. targets는 기기 토큰별 플랫폼이다. */
data class PushMessage(
    val targets: Map<String, Platform>,
    val title: String,
    val body: String,
    val data: Map<String, String>,
)
