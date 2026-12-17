package com.cklob.momishere.domain.notification

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** 매일 새벽 4시, 보관 기간이 지난 알림 이력을 정리한다. */
@Component
class NotificationHistoryCleanupScheduler(
    private val notificationService: NotificationService,
) {
    @Scheduled(cron = "0 0 4 * * *")
    fun deleteExpiredHistories() {
        notificationService.deleteExpiredHistories()
    }
}
