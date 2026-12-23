package com.cklob.momishere.domain.dailycare

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.LocalDate

enum class DailyNoticeKind {
    MORNING,
    EXPIRY,
    WEEKLY,
    WELLBEING,
}

/** 하루 한 번 보내는 알림의 마지막 발송일. 회원·종류당 한 행이다. */
@Entity
@Table(name = "daily_notice")
class DailyNotice(
    @Column(nullable = false)
    val memberId: Long,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    val kind: DailyNoticeKind,
    @Column(nullable = false)
    val lastSentOn: LocalDate,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
