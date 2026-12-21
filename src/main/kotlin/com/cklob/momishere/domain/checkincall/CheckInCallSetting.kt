package com.cklob.momishere.domain.checkincall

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

/** 회원당 한 행. 엄마 안부 전화(수신 화면) 설정을 담는다. 기본값은 꺼짐. */
@Entity
@Table(name = "check_in_call_setting")
class CheckInCallSetting(
    @Column(nullable = false, unique = true)
    val memberId: Long,
    @Column(nullable = false)
    var enabled: Boolean = false,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    var frequency: CheckInCallFrequency = CheckInCallFrequency.DAILY,
    @Column(nullable = false)
    var preferredWindowStart: LocalTime = DEFAULT_WINDOW_START,
    @Column(nullable = false)
    var preferredWindowEnd: LocalTime = DEFAULT_WINDOW_END,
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
) {
    companion object {
        val DEFAULT_WINDOW_START: LocalTime = LocalTime.of(10, 0)
        val DEFAULT_WINDOW_END: LocalTime = LocalTime.of(20, 0)
    }
}
