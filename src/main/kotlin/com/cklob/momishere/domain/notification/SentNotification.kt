package com.cklob.momishere.domain.notification

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 실제 발송(또는 발송 시도) 기록. 같은 날 같은 dedupKey 중복 발송을 막는 데 쓴다. */
@Entity
@Table(name = "sent_notification")
class SentNotification(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false, length = 100)
    val dedupKey: String,
    @Column(nullable = false)
    val sentAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
