package com.cklob.momishere.domain.pattern

import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

interface ActivityPatternRepository : JpaRepository<ActivityPattern, Long> {
    fun findByMemberIdAndActivityKey(
        memberId: Long,
        activityKey: String,
    ): ActivityPattern?

    fun findAllByMemberIdAndActivityKeyIn(
        memberId: Long,
        activityKeys: Collection<String>,
    ): List<ActivityPattern>

    /** 예정일이 지난(또는 지금인) 패턴 중 알림을 켠 것. 잔소리 스케줄러가 알릴 대상을 고를 때 쓴다. */
    fun findAllByNextDueAtLessThanEqualAndNotificationEnabledTrue(now: Instant): List<ActivityPattern>
}
