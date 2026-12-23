package com.cklob.momishere.domain.briefing

/** AI 항목의 종류. AI 서비스 응답의 kind와 같다. */
enum class BriefingItemKind {
    SUPPLIES,

    /** 집안일. sourceId가 원본 루틴이다. */
    CHORE,

    /** 겹치는 두 일정의 조정. */
    CONFLICT,
    OUTING,
}
