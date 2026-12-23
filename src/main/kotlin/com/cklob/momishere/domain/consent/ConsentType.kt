package com.cklob.momishere.domain.consent

/** 기능별로 따로 켜고 끌 수 있는 동의 항목. */
enum class ConsentType {
    /** 가족·가까운 사람 연결 및 일상 공유 */
    FAMILY_CONNECT,

    /** 캘린더·날씨 연동 */
    CALENDAR_INTEGRATION,

    /** 음성 대화·합성 음성 이용 */
    VOICE,

    /** 실제 부모 기반 AI 클론 생성·이용 */
    CLONE,

    /** 성인 음성 제공자의 음색 등록·이용(음성 클로닝). VOICE와 따로 받는다 */
    VOICE_CLONE,

    /** 채팅과 통화에서 말한 음식과 집 같은 생활 사실을 기억하기. 서버 설정이 켜졌을 때만 받는다 (ADR 0025) */
    AI_MEMORY,
}
