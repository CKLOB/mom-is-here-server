package com.cklob.momishere.domain.briefing

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.time.LocalDate

/** 하루치 브리핑을 만들었다는 기록. 항목이 모두 정리된 뒤에도 남아 AI를 다시 부르지 않게 한다. */
@Entity
@Table(name = "briefing_summary")
class BriefingSummary(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false)
    val briefingDate: LocalDate,
    /** AI가 쓴 요약. AI가 실패했으면 null이다. */
    @Column(length = 500)
    val aiSummary: String?,
    /** 요약을 쓸 때의 일정·루틴·언어·말투([summaryBasis]). 지금과 다르면 요약을 쓰지 않는다. */
    @Column(nullable = false, length = 64)
    val basis: String,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
