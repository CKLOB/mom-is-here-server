package com.cklob.momishere.domain.routine

import java.time.Instant

interface RoutineService {
    fun createRoutine(
        memberId: Long,
        reqDto: CreateRoutineReqDto,
    ): RoutineResDto

    fun listRoutines(memberId: Long): List<RoutineResDto>

    fun getRoutine(
        memberId: Long,
        routineId: Long,
    ): RoutineResDto

    /** 완료로 기록하면 다음 예정일이 다시 계산된다. */
    fun completeRoutine(
        memberId: Long,
        routineId: Long,
        completedAt: Instant,
    ): RoutineResDto

    /** 완료로 치지 않고 다음 예정일만 미룬다. */
    fun postponeRoutine(
        memberId: Long,
        routineId: Long,
        days: Int,
    ): RoutineResDto

    fun deleteRoutine(
        memberId: Long,
        routineId: Long,
    )

    /** 두 시각 사이에 완료한 루틴을 이름별 횟수로, 많이 한 순서로 돌려준다. 지운 루틴은 뺀다. */
    fun countCompletions(
        memberId: Long,
        from: Instant,
        to: Instant,
    ): List<RoutineCount>
}

data class RoutineCount(
    val name: String,
    val count: Int,
)
