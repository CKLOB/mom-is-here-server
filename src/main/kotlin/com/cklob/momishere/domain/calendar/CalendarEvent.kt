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
    val title: String,
    @Column(nullable = false)
    val startAt: Instant,
    @Column(nullable = false)
    val endAt: Instant,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
