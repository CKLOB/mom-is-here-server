package com.cklob.momishere.domain.notification

import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

interface SentNotificationRepository : JpaRepository<SentNotification, Long> {
    fun existsByMemberIdAndDedupKey(
        memberId: Long,
        dedupKey: String,
    ): Boolean

    fun countByMemberIdAndSentAtAfter(
        memberId: Long,
        sentAtAfter: Instant,
    ): Long
}
