package com.cklob.momishere.domain.checkincall

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** 엄마 안부 전화 발신과 미응답(MISSED) 전환을 주기적으로 처리한다. */
@Component
class CheckInCallScheduler(
    private val checkInCallService: CheckInCallService,
) {
    @Scheduled(cron = "0 * * * * *")
    fun dispatchDueCheckInCalls() {
        checkInCallService.dispatchDueCheckInCalls()
    }

    @Scheduled(fixedDelayString = "\${check-in-call.miss-check-interval-ms:30000}")
    fun markMissedCheckInCalls() {
        checkInCallService.markMissedCheckInCalls()
    }
}
