package com.cklob.momishere.domain.briefing

interface BriefingService {
    /**
     * 오늘치 브리핑이 없으면 일정·날씨·미완료 작업으로 만들고, 있으면 AI를 다시 부르지 않고 지금 일정·루틴에 맞춘다.
     * 우선순위 순으로 정렬한다.
     */
    fun getTodayBriefing(memberId: Long): List<BriefingItemResDto>

    /** 오늘 할 일 요약. AI 요약이 지금과 맞지 않으면 남은 할 일로 만든 기본 문구를 준다. */
    fun getTodaySummary(memberId: Long): BriefingSummaryResDto

    /** 했다고 표시한다. 루틴 항목이면 루틴도 한 번만 완료 처리한다. */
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
