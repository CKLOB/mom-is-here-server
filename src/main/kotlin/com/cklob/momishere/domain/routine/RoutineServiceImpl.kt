package com.cklob.momishere.domain.routine

import com.cklob.momishere.domain.pattern.PatternService
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
@Transactional(readOnly = true)
class RoutineServiceImpl(
    private val routineTaskRepository: RoutineTaskRepository,
    private val patternService: PatternService,
) : RoutineService {
    @Transactional
    override fun createRoutine(
        memberId: Long,
        reqDto: CreateRoutineReqDto,
    ): RoutineResDto {
        val routine =
            routineTaskRepository.save(
                RoutineTask(memberId = memberId, name = reqDto.name, category = reqDto.category),
            )
        val pattern = patternService.setUserCycle(memberId, activityKeyFor(requireNotNull(routine.id)), reqDto.initialCycleDays)
        return routine.toResDto(pattern)
    }

    override fun listRoutines(memberId: Long): List<RoutineResDto> {
        val routines = routineTaskRepository.findAllByMemberId(memberId)
        val patterns = patternService.getPatterns(memberId, routines.map { activityKeyFor(requireNotNull(it.id)) })
        return routines.map { it.toResDto(patterns.getValue(activityKeyFor(requireNotNull(it.id)))) }
    }

    override fun getRoutine(
        memberId: Long,
        routineId: Long,
    ): RoutineResDto = findOwnedRoutine(memberId, routineId).toResDto(patternService.getPattern(memberId, activityKeyFor(routineId)))

    @Transactional
    override fun completeRoutine(
        memberId: Long,
        routineId: Long,
        completedAt: Instant,
    ): RoutineResDto {
        val routine = findOwnedRoutine(memberId, routineId)
        val pattern = patternService.recordCompletion(memberId, activityKeyFor(routineId), completedAt)
        return routine.toResDto(pattern)
    }

    @Transactional
    override fun postponeRoutine(
        memberId: Long,
        routineId: Long,
        days: Int,
    ): RoutineResDto {
        val routine = findOwnedRoutine(memberId, routineId)
        val pattern = patternService.postpone(memberId, activityKeyFor(routineId), days)
        return routine.toResDto(pattern)
    }

    @Transactional
    override fun deleteRoutine(
        memberId: Long,
        routineId: Long,
    ) {
        val routine = findOwnedRoutine(memberId, routineId)
        patternService.deletePattern(memberId, activityKeyFor(routineId))
        routineTaskRepository.delete(routine)
    }

    override fun countCompletions(
        memberId: Long,
        from: Instant,
        to: Instant,
    ): List<RoutineCount> {
        val names = routineTaskRepository.findAllByMemberId(memberId).associate { activityKeyFor(requireNotNull(it.id)) to it.name }
        return patternService
            .listCompletedKeys(memberId, from, to)
            .mapNotNull { names[it] }
            .groupingBy { it }
            .eachCount()
            .map { (name, count) -> RoutineCount(name, count) }
            .sortedByDescending { it.count }
    }

    private fun findOwnedRoutine(
        memberId: Long,
        routineId: Long,
    ): RoutineTask {
        val routine =
            routineTaskRepository.findById(routineId).orElseThrow {
                ExpectedException("존재하지 않는 루틴입니다.", HttpStatus.NOT_FOUND)
            }
        if (routine.memberId != memberId) {
            throw ExpectedException("본인의 루틴만 바꿀 수 있습니다.", HttpStatus.FORBIDDEN)
        }
        return routine
    }
}
