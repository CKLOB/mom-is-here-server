package com.cklob.momishere.domain.pattern

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.LocalDate

interface PatternAnalysisSettingRepository : JpaRepository<PatternAnalysisSetting, Long> {
    fun findByMemberId(memberId: Long): PatternAnalysisSetting?

    /** 두 번 눌러 동시에 들어와도 회원당 한 행만 남도록 한 문장으로 저장한다. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        value =
            "INSERT INTO pattern_analysis_setting (member_id, enabled) VALUES (:memberId, :enabled) " +
                "ON CONFLICT (member_id) DO UPDATE SET enabled = EXCLUDED.enabled",
        nativeQuery = true,
    )
    fun saveEnabled(
        memberId: Long,
        enabled: Boolean,
    ): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        value =
            "INSERT INTO pattern_analysis_setting (member_id, busy_day_answered_on) VALUES (:memberId, :today) " +
                "ON CONFLICT (member_id) DO UPDATE SET busy_day_answered_on = EXCLUDED.busy_day_answered_on",
        nativeQuery = true,
    )
    fun saveBusyDayAnsweredOn(
        memberId: Long,
        today: LocalDate,
    ): Int
}
