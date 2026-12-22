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
