package com.cklob.momishere.domain.briefing

enum class BriefingSourceType {
    ROUTINE,
    CALENDAR,
    WEATHER,

    /** AI 서비스(/v1/briefings)가 만든 항목. 집안일([BriefingItemKind.CHORE])만 원본 루틴 id가 있다. */
    AI,
}
