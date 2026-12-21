package com.cklob.momishere.domain.checkincall

import org.springframework.data.jpa.repository.JpaRepository

interface CheckInCallSettingRepository : JpaRepository<CheckInCallSetting, Long> {
    fun findByMemberId(memberId: Long): CheckInCallSetting?

    fun findAllByEnabledTrue(): List<CheckInCallSetting>
}
