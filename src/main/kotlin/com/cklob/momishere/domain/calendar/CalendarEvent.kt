package com.cklob.momishere.domain.calendar

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

enum class CalendarEventSource {
    /** 휴대폰 캘린더에서 온 일정. 구분하기 전(V67 이전)에 저장해 출처를 모르는 일정도 여기에 둔다. 연동을 끄면 지운다. */
    DEVICE,

    /** 회원이 앱에서 직접 적은 일정. 연동과 상관없이 남는다. */
    MANUAL,
}

/** 휴대폰 캘린더에서 왔거나 회원이 직접 적은 일정 하나 (docs/spec/calendar-event.md). */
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
    var allDay: Boolean = false,
    @Column(length = 100)
    var location: String? = null,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    var source: CalendarEventSource = CalendarEventSource.DEVICE,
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
        allDay: Boolean,
    ) {
        this.title = title
        this.startAt = startAt
        this.endAt = endAt
        this.allDay = allDay
    }
}
