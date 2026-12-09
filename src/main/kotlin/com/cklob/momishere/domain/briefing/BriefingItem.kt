package com.cklob.momishere.domain.briefing

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.time.LocalDate

/** 하루치 브리핑 항목 하나. 근거(reason)와 우선순위를 가진다. */
@Entity
@Table(name = "briefing_item")
class BriefingItem(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false)
    val briefingDate: LocalDate,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    val sourceType: BriefingSourceType,
    @Column
    val sourceId: Long?,
    @Column(nullable = false, length = 100)
    val title: String,
    @Column(nullable = false, length = 300)
    val reason: String,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    val priority: BriefingPriority,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    var status: BriefingStatus = BriefingStatus.PENDING,
    @Column(length = 300)
    var note: String? = null,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Column(nullable = false)
    var updatedAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
