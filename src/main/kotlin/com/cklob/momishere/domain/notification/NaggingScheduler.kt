package com.cklob.momishere.domain.notification

import com.cklob.momishere.domain.pattern.ActivityPatternRepository
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Instant
import java.time.temporal.ChronoUnit

/** 매시 정각, 예정일이 지난 생활 패턴(LIV-01)을 찾아 잔소리를 보낸다. */
@Component
class NaggingScheduler(
    private val activityPatternRepository: ActivityPatternRepository,
    private val notificationService: NotificationService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(cron = "0 0 * * * *")
    fun sendDueNagging() {
        val now = Instant.now()
        activityPatternRepository.findAllByNextDueAtLessThanEqualAndNotificationEnabledTrue(now).forEach {
            val nextDueAt = it.nextDueAt
            val overdueDays = if (nextDueAt == null) 0 else ChronoUnit.DAYS.between(nextDueAt, now).toInt()
            try {
                notificationService.sendNagging(it.memberId, it.activityKey, overdueDays)
            } catch (e: Exception) {
                log.warn("Failed to send nagging memberId={} patternId={}", it.memberId, it.id, e)
            }
        }
    }
}
