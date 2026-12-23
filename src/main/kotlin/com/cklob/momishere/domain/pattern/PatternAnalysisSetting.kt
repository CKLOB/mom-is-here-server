package com.cklob.momishere.domain.pattern

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.LocalDate

/** 회원당 한 행. 행이 없으면 분석을 켠 것으로 본다. */
@Entity
@Table(name = "pattern_analysis_setting")
class PatternAnalysisSetting(
    @Column(nullable = false, unique = true)
    val memberId: Long,
    @Column(nullable = false)
    val enabled: Boolean = true,
    /** 바쁜 날 제안에 마지막으로 답한 날. 그날은 다시 제안하지 않는다. */
    @Column
    val busyDayAnsweredOn: LocalDate? = null,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
