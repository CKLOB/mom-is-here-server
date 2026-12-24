package com.cklob.momishere.domain.notification

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface NotificationSettingRepository : JpaRepository<NotificationSetting, Long> {
    fun findByMemberId(memberId: Long): NotificationSetting?

    @Query("SELECT s.memberId FROM NotificationSetting s WHERE s.enabled = true AND s.wakeUpProposalEnabled = true")
    fun findWakeUpProposalMemberIds(): List<Long>

    /** 두 번 눌러 동시에 들어와도 회원당 한 행만 남도록, 없을 때만 기본값 행을 한 문장으로 만든다. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        value = "INSERT INTO notification_setting (member_id) VALUES (:memberId) ON CONFLICT (member_id) DO NOTHING",
        nativeQuery = true,
    )
    fun insertDefaultIfAbsent(memberId: Long): Int
}
