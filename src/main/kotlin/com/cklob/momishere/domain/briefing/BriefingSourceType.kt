package com.cklob.momishere.domain.briefing

enum class BriefingSourceType {
    ROUTINE,
    CALENDAR,
    WEATHER,

    /** AI 서비스(/v1/briefings)가 만든 항목. 원본 id가 없다. */
    AI,
}
