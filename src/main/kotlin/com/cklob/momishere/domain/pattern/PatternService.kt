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

    /** 여러 활동의 패턴을 한 번에 조회한다. 패턴이 없는 활동도 [getPattern]과 같은 기본값으로 담는다. */
    fun getPatterns(
        memberId: Long,
        activityKeys: Collection<String>,
    ): Map<String, PatternResDto>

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

    /** 두 시각 사이의 완료 기록마다 activityKey를 하나씩 돌려준다. */
    fun listCompletedKeys(
        memberId: Long,
        from: Instant,
        to: Instant,
    ): List<String>
}
