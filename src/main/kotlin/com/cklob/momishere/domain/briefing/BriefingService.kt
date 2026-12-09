package com.cklob.momishere.domain.briefing

interface BriefingService {
    /** 오늘치 브리핑이 없으면 일정·날씨·미완료 작업으로 만들고, 있으면 그대로 돌려준다. 우선순위 순으로 정렬한다. */
    fun getTodayBriefing(memberId: Long): List<BriefingItemResDto>

    fun accept(
        memberId: Long,
        itemId: Long,
    ): BriefingItemResDto

    fun exclude(
        memberId: Long,
        itemId: Long,
    ): BriefingItemResDto

    fun modify(
        memberId: Long,
        itemId: Long,
        note: String,
    ): BriefingItemResDto
}
