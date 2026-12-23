package com.cklob.momishere.domain.pattern

enum class CycleSource {
    /** 완료 이력에서 통계로 추정한 주기 */
    ESTIMATED,

    /** 사용자가 직접 정했거나 제안을 수락한 주기. 새 완료 기록이 쌓여도 덮어쓰지 않는다. 주기와 요일이 모두 없으면 한 번만 할 일이다. */
    OBSERVED,
}
