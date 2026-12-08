package com.cklob.momishere.domain.pattern

import java.time.Instant

interface PatternService {
    /** 완료를 기록하고, 추정 주기와 다음 예정일을 갱신한다. */
    fun recordCompletion(
        memberId: Long,
        activityKey: String,
        completedAt: Instant,
    ): PatternResDto

    /** 사용자가 주기를 직접 정한다. 이후 완료 기록은 다음 예정일만 밀고 주기는 바꾸지 않는다. */
    fun setUserCycle(
        memberId: Long,
        activityKey: String,
        cycleDays: Int,
    ): PatternResDto

    fun getPattern(
        memberId: Long,
        activityKey: String,
    ): PatternResDto

    /** 완료로 치지 않고 다음 예정일만 뒤로 미룬다. */
    fun postpone(
        memberId: Long,
        activityKey: String,
        days: Int,
    ): PatternResDto

    /** activityKey를 더는 쓰지 않을 때(예: 루틴 삭제) 추정 상태를 지운다. */
    fun deletePattern(
        memberId: Long,
        activityKey: String,
    )
}
