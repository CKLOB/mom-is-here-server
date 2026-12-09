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
}
