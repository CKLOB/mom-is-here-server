package com.cklob.momishere.domain.notification

import org.springframework.data.jpa.repository.JpaRepository

interface NotificationSettingRepository : JpaRepository<NotificationSetting, Long> {
    fun findByMemberId(memberId: Long): NotificationSetting?
}
