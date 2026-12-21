package com.cklob.momishere.domain.calendar

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 앱이 기기 캘린더에서 읽어 전달한 일정 하나 (docs/adr/0004). */
@Entity
@Table(name = "calendar_event")
class CalendarEvent(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false, length = 100)
    var title: String,
    @Column(nullable = false)
    var startAt: Instant,
    @Column(nullable = false)
    var endAt: Instant,
    @Column(length = 255)
    val externalId: String? = null,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
) {
    fun update(
        title: String,
        startAt: Instant,
        endAt: Instant,
    ) {
        this.title = title
        this.startAt = startAt
        this.endAt = endAt
    }
}
