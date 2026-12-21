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

/** 사용자 알림함 이력. 방해 금지·스누즈로 푸시를 생략한 알림도 기록한다. */
@Entity
@Table(name = "notification_history")
class NotificationHistory(
    @Column(nullable = false)
    val memberId: Long,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    val kind: NotificationKind,
    @Column(nullable = false, length = 100)
    val title: String,
    @Column(nullable = false, columnDefinition = "TEXT")
    val body: String,
    @Column(length = 255)
    val deepLink: String? = null,
    @Column
    var readAt: Instant? = null,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
