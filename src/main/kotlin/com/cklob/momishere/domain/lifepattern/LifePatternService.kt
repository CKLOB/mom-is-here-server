package com.cklob.momishere.domain.lifepattern

interface LifePatternService {
    /** 본인의 루틴·일정·구매 기록을 분석한다. 분석을 껐으면 기록을 읽지 않고 빈 결과를 돌려준다. */
    fun getLifePattern(memberId: Long): LifePatternResDto

    fun updateSetting(
        memberId: Long,
        enabled: Boolean,
    ): LifePatternResDto

    /** 바쁜 날 제안을 수락해 루틴을 오늘로 당긴다. 오늘 이미 답했으면 그대로 돌려준다. */
    fun acceptBusyDay(
        memberId: Long,
        routineId: Long,
    ): LifePatternResDto

    /** 바쁜 날 제안을 거절한다. 오늘은 다시 제안하지 않는다. */
    fun rejectBusyDay(memberId: Long): LifePatternResDto

    /** 다시 살 때 제안을 수락해 장보기 목록에 담는다. 오늘 이미 답했으면 그대로 돌려준다. */
    fun acceptRepurchase(
        memberId: Long,
        purchaseId: Long,
    ): LifePatternResDto

    /** 다시 살 때 제안을 거절한다. 그 물품은 한동안 다시 제안하지 않는다. */
    fun rejectRepurchase(
        memberId: Long,
        purchaseId: Long,
    ): LifePatternResDto
}
