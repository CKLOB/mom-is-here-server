package com.cklob.momishere.domain.share

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** 매일 새벽 4시, 보관 기간이 지난 소식 신고를 정리한다. */
@Component
class SharedPostReportCleanupScheduler(
    private val shareService: ShareService,
) {
    @Scheduled(cron = "0 0 4 * * *")
    fun deleteExpiredReports() {
        shareService.deleteExpiredReports()
    }
}
