package com.cklob.momishere.domain.ai.call

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** 1분마다 끝난 AI 통화의 요약을 가져오고 보관 기간이 지난 요약을 지운다. */
@Component
class CallMemoScheduler(
    private val callMemoService: CallMemoService,
) {
    @Scheduled(cron = "30 * * * * *")
    fun sync() {
        callMemoService.sync()
    }
}
