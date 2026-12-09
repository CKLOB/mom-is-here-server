package com.cklob.momishere.domain.ai.call

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** 10분마다 앱이 종료를 보내지 않아 열려 있는 AI 통화를 닫는다. */
@Component
class StaleCallScheduler(
    private val aiCallService: AiCallService,
) {
    @Scheduled(cron = "0 */10 * * * *")
    fun endStaleCalls() {
        aiCallService.endStaleCalls()
    }
}
