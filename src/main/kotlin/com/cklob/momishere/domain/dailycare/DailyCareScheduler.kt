package com.cklob.momishere.domain.dailycare

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** 조용한 시간이 늦게 끝나는 회원도 받도록 몇 시간 동안 다시 확인한다. 하루 한 번만 나가는 것은 daily_notice가 지킨다. */
@Component
class DailyCareScheduler(
    private val dailyCareService: DailyCareService,
) {
    @Scheduled(cron = "0 5 8-11 * * *")
    fun sendMorning() {
        dailyCareService.sendMorning()
    }

    @Scheduled(cron = "0 5 17-20 * * *")
    fun sendExpiry() {
        dailyCareService.sendExpiry()
    }

    @Scheduled(cron = "0 10 19-21 * * SUN")
    fun sendWeekly() {
        dailyCareService.sendWeekly()
    }
}
