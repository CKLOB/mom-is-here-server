package com.cklob.momishere.domain.calendar

import org.springframework.data.jpa.repository.JpaRepository

interface CalendarSyncSettingRepository : JpaRepository<CalendarSyncSetting, Long> {
    fun findByMemberId(memberId: Long): CalendarSyncSetting?
}
