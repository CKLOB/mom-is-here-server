package com.cklob.momishere.domain.pattern

import jakarta.persistence.Column
import jakarta.persistence.Convert
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime

/** 회원·활동별 추정한 반복 주기. memberId + activityKey당 하나다. */
@Entity
@Table(name = "activity_pattern")
class ActivityPattern(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false, length = 50)
    val activityKey: String,
    @Column
    var cycleDays: Int? = null,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    var source: CycleSource = CycleSource.ESTIMATED,
    @Column
    var lastCompletedAt: Instant? = null,
    @Column
    var nextDueAt: Instant? = null,
    @Column(nullable = false)
    var updatedAt: Instant = Instant.now(),
    /** 반복 요일. 있으면 cycleDays 대신 이 요일로 다음 예정일을 정한다. */
    @Convert(converter = WeekdaysConverter::class)
    @Column(length = 60)
    var weekdays: Set<DayOfWeek>? = null,
    @Column(nullable = false)
    var notificationEnabled: Boolean = true,
    /** 회원이 주기를 정하거나 주기 제안에 답한 시각. 그 뒤 완료 기록이 쌓여야 다시 제안한다. */
    @Column
    var cycleDecidedAt: Instant? = null,
    /** 회원이 정한 예정 시각. 없으면 요일 반복은 [DAY_DUE_TIME], 며칠마다는 마지막 완료 시각을 따른다. */
    @Column
    var repeatTime: LocalTime? = null,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
) {
    /** 회원이 반복 없이 날짜만 정한 일인지. 완료하면 다음 예정일이 없다. */
    fun isOneTime(): Boolean = source == CycleSource.OBSERVED && cycleDays == null && weekdays == null
}
