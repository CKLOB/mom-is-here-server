package com.cklob.momishere.domain.calendar

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 회원당 한 행. 연동 여부와 날씨용 지역을 담는다. */
@Entity
@Table(name = "calendar_sync_setting")
class CalendarSyncSetting(
    @Column(nullable = false, unique = true)
    val memberId: Long,
    @Column(nullable = false)
    var enabled: Boolean = false,
    @Column(length = 50)
    var regionCode: String? = null,
    @Column(nullable = false)
    var updatedAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
