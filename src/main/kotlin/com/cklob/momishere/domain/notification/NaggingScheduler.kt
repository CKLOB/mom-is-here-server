package com.cklob.momishere.domain.notification

import com.cklob.momishere.domain.pattern.ActivityPatternRepository
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Instant

/** 매시 정각, 예정일이 지난 생활 패턴(LIV-01)을 찾아 잔소리를 보낸다. */
@Component
class NaggingScheduler(
    private val activityPatternRepository: ActivityPatternRepository,
    private val notificationService: NotificationService,
) {
    @Scheduled(cron = "0 0 * * * *")
    fun sendDueNagging() {
        activityPatternRepository.findAllByNextDueAtLessThanEqual(Instant.now()).forEach {
            notificationService.sendNagging(it.memberId, it.activityKey)
        }
    }
}
