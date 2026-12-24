package com.cklob.momishere.domain.routine

import com.cklob.momishere.domain.pattern.PostponementSummary
import java.time.Instant

interface RoutineService {
    fun createRoutine(
        memberId: Long,
        reqDto: CreateRoutineReqDto,
        detail: RepeatDetail? = null,
    ): RoutineResDto

    /** 끝낸 한 번만 할 일은 뺀다. */
    fun listRoutines(memberId: Long): List<RoutineResDto>

    /** 생활 패턴 분석에 쓸 루틴별 기록. 한 번만 할 일과 '마지막으로 한 날'로 적은 완료는 뺀다. */
    fun listRoutineRecords(memberId: Long): List<RoutineRecord>

    fun getRoutine(
        memberId: Long,
        routineId: Long,
    ): RoutineResDto

    /** 끝낸 한 번만 할 일도 찾는다. 없거나 다른 회원의 것이면 null이다. */
    fun findRoutine(
        memberId: Long,
        routineId: Long,
    ): RoutineResDto?

    /** 이름, 반복(며칠마다 또는 요일), 알림을 보낸 것만 바꾼다. [detail]이 null이면 시각과 장소를 그대로 둔다. */
    fun updateRoutine(
        memberId: Long,
        routineId: Long,
        reqDto: UpdateRoutineReqDto,
        detail: RepeatDetail? = null,
    ): RoutineResDto

    /** 완료 기록이나 미룬 기록으로 만든 주기 제안을 수락해 주기와 다음 예정일을 바꾼다. 이미 그 주기면 그대로 돌려준다. */
    fun acceptCycleSuggestion(
        memberId: Long,
        routineId: Long,
        cycleDays: Int,
    ): RoutineResDto

    /** 주기 제안을 거절한다. 주기는 그대로고, 새 완료 기록이 쌓일 때까지 다시 제안하지 않는다. */
    fun rejectCycleSuggestion(
        memberId: Long,
        routineId: Long,
    ): RoutineResDto

    /** 완료로 기록하면 다음 예정일이 다시 계산된다. */
    fun completeRoutine(
        memberId: Long,
        routineId: Long,
        completedAt: Instant,
    ): RoutineResDto

    /** 완료로 치지 않고 다음 예정일만 미룬다. 이미 밀린 예정일은 지금부터 센다. */
    fun postponeRoutine(
        memberId: Long,
        routineId: Long,
        days: Int,
    ): RoutineResDto

    /** 다음 예정일을 [days]일 앞당긴다. */
    fun advanceRoutine(
        memberId: Long,
        routineId: Long,
        days: Int,
    ): RoutineResDto

    fun deleteRoutine(
        memberId: Long,
        routineId: Long,
    )

    /** 지운 루틴을 새 ID로 다시 만든다. 주기, 예정일, 알림 여부, 시각, 장소와 완료 기록이 돌아오고 미룬 기록은 돌아오지 않는다. */
    fun restoreRoutine(
        memberId: Long,
        deleted: RoutineResDto,
    ): RoutineResDto

    /** [changedAt]부터 한 완료나 미루기 한 번을 없던 일로 하고 [before]의 마지막 완료와 예정일로 되돌린다. */
    fun restoreSchedule(
        memberId: Long,
        routineId: Long,
        before: RoutineResDto,
        changedAt: Instant,
    ): RoutineResDto

    /** 이름, 반복, 시각을 [before]의 값으로 되돌린다. 장소는 바꾸지 않는다. 마지막 완료와 예정일도 되돌린다. */
    fun restoreRepeat(
        memberId: Long,
        before: RoutineResDto,
    ): RoutineResDto

    /** 두 시각 사이에 완료한 루틴의 ID. 지운 루틴과 '마지막으로 한 날'은 뺀다. */
    fun findCompletedRoutineIds(
        memberId: Long,
        from: Instant,
        to: Instant,
    ): Set<Long>

    /** 두 시각 사이에 완료한 루틴을 이름별 횟수로, 많이 한 순서로 돌려준다. 지운 루틴과 '마지막으로 한 날'은 뺀다. */
    fun countCompletions(
        memberId: Long,
        from: Instant,
        to: Instant,
    ): List<RoutineCount>
}

data class RoutineRecord(
    val routine: RoutineResDto,
    val completedAt: List<Instant>,
    /** 분석을 껐으면 null이다. */
    val postponement: PostponementSummary?,
)

data class RoutineCount(
    val name: String,
    val count: Int,
)
