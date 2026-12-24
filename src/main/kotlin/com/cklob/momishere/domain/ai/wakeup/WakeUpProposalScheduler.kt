package com.cklob.momishere.domain.ai.wakeup

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** 저녁 8시와 9시대에만 돌아 새벽에는 묻지 않는다. 미루기가 끝난 회원과 늦게 적은 일정도 보도록 10분마다 다시 확인한다. */
@Component
class WakeUpProposalScheduler(
    private val wakeUpProposalService: WakeUpProposalService,
) {
    // 정각의 잔소리, 5분마다의 일정 알림과 하루 한도를 함께 세므로 비켜 돈다.
    @Scheduled(cron = "0 2/10 20-21 * * *")
    fun proposeAll() {
        wakeUpProposalService.proposeAll()
    }
}
