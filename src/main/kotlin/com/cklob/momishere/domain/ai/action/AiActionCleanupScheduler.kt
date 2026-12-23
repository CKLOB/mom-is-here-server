package com.cklob.momishere.domain.ai.action

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** 10분마다 기간이 지난 말로 시킨 일의 기록과 확인 대기를 지운다. */
@Component
class AiActionCleanupScheduler(
    private val aiActionService: AiActionService,
) {
    @Scheduled(cron = "45 */10 * * * *")
    fun deleteExpired() {
        aiActionService.deleteExpired()
    }
}
