package com.cklob.momishere.domain.notification

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.time.LocalTime

/** 회원 하나당 한 행. 알림 강도·조용한 시간·끄기·미루기·종류별 수신 여부를 담는다. */
@Entity
@Table(name = "notification_setting")
class NotificationSetting(
    @Column(nullable = false, unique = true)
    val memberId: Long,
    @Column(nullable = false)
    var enabled: Boolean = true,
    @Column(nullable = false)
    var careEnabled: Boolean = true,
    @Column(nullable = false)
    var familyEnabled: Boolean = true,
    @Column(nullable = false)
    var eventReminderEnabled: Boolean = true,
    /** 내일 일정에 맞춰 깨워줄지 묻는 제안(#292). 회원이 켜야 받는다. */
    @Column(nullable = false)
    var wakeUpProposalEnabled: Boolean = false,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    var intensity: NotificationIntensity = NotificationIntensity.MEDIUM,
    @Column
    var quietHoursStart: LocalTime? = null,
    @Column
    var quietHoursEnd: LocalTime? = null,
    @Column
    var snoozeUntil: Instant? = null,
    @Column(nullable = false)
    var updatedAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)

/** 조용한 시간을 정한 적이 없으면(null) 앱이 보여주는 기본값과 같은 밤 시간을 쓴다. 앱에는 조용한 시간만 끄는 메뉴가 없다. */
val DEFAULT_QUIET_HOURS_START: LocalTime = LocalTime.of(23, 0)
val DEFAULT_QUIET_HOURS_END: LocalTime = LocalTime.of(8, 0)

val NotificationSetting.effectiveQuietHoursStart: LocalTime get() = quietHoursStart ?: DEFAULT_QUIET_HOURS_START
val NotificationSetting.effectiveQuietHoursEnd: LocalTime get() = quietHoursEnd ?: DEFAULT_QUIET_HOURS_END
