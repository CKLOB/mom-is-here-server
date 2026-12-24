package com.cklob.momishere.domain.routine

import com.cklob.momishere.domain.pattern.PatternResDto
import com.cklob.momishere.domain.pattern.PatternService
import com.cklob.momishere.domain.pattern.PostponementSummary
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
        detail: RepeatDetail?,
    ): RoutineResDto {
        if (listOfNotNull(reqDto.initialCycleDays, reqDto.weekdays, reqDto.dueOn).size != 1) {
            throw ExpectedException("initialCycleDays, weekdays, dueOn 중 하나만 보내야 합니다.", HttpStatus.BAD_REQUEST)
        }
        val routine =
            routineTaskRepository.save(
                RoutineTask(memberId = memberId, name = reqDto.name, category = reqDto.category, location = detail?.location),
            )
        val activityKey = activityKeyFor(requireNotNull(routine.id))
        // 첫 예정일이 이 시각을 따르도록 반복보다 먼저 정한다.
        detail?.time?.let { patternService.setRepeatTime(memberId, activityKey, it) }
        val pattern =
            reqDto.dueOn?.let { patternService.setOnce(memberId, activityKey, it) }
                ?: reqDto.weekdays?.let { patternService.setWeekdays(memberId, activityKey, it) }
                ?: patternService.setUserCycle(memberId, activityKey, requireNotNull(reqDto.initialCycleDays))
        return routine.toResDto(pattern)
    }

    override fun listRoutines(memberId: Long): List<RoutineResDto> {
        val routines = routineTaskRepository.findAllByMemberId(memberId)
        val patterns = patternService.getPatterns(memberId, routines.map { activityKeyFor(requireNotNull(it.id)) })
        return routines.map { it.toResDto(patterns.getValue(activityKeyFor(requireNotNull(it.id)))) }.filterNot { it.isFinished() }
    }

    override fun listRoutineRecords(memberId: Long): List<RoutineRecord> {
        val routines = routineTaskRepository.findAllByMemberId(memberId)
        val patterns = patternService.getPatterns(memberId, routines.map { activityKeyFor(requireNotNull(it.id)) })
        return routines.mapNotNull {
            val pattern = patterns.getValue(activityKeyFor(requireNotNull(it.id)))
            if (pattern.oneTime) return@mapNotNull null
            RoutineRecord(
                routine = it.toResDto(pattern),
                completedAt = pattern.recentCompletedAt.filter(it::isActualCompletion),
                postponement = it.postponementOf(pattern),
            )
        }
    }

    override fun getRoutine(
        memberId: Long,
        routineId: Long,
    ): RoutineResDto = findOwnedRoutine(memberId, routineId).toResDto(patternService.getPattern(memberId, activityKeyFor(routineId)))

    override fun findRoutine(
        memberId: Long,
        routineId: Long,
    ): RoutineResDto? =
        routineTaskRepository
            .findByIdAndMemberId(routineId, memberId)
            ?.toResDto(patternService.getPattern(memberId, activityKeyFor(routineId)))

    @Transactional
    override fun updateRoutine(
        memberId: Long,
        routineId: Long,
        reqDto: UpdateRoutineReqDto,
        detail: RepeatDetail?,
    ): RoutineResDto {
        if (reqDto.cycleDays != null && reqDto.weekdays != null) {
            throw ExpectedException("cycleDays와 weekdays는 함께 보낼 수 없습니다.", HttpStatus.BAD_REQUEST)
        }
        val routine = findOwnedRoutine(memberId, routineId)
        val activityKey = activityKeyFor(routineId)
        val current = patternService.getPattern(memberId, activityKey)
        reqDto.name?.let { routine.name = it }
        if (detail != null) {
            routine.location = detail.location
            if (detail.time != current.repeatTime) patternService.setRepeatTime(memberId, activityKey, detail.time)
        }
        // 반복이 그대로면 미뤄 둔 예정일을 지키도록 다시 계산하지 않는다.
        reqDto.cycleDays?.takeIf { it != current.cycleDays }?.let { patternService.setUserCycle(memberId, activityKey, it) }
        reqDto.weekdays?.takeIf { it != current.weekdays.toSet() }?.let { patternService.setWeekdays(memberId, activityKey, it) }
        reqDto.notificationEnabled?.let { patternService.setNotificationEnabled(memberId, activityKey, it) }
        return routine.toResDto(patternService.getPattern(memberId, activityKey))
    }

    @Transactional
    override fun acceptCycleSuggestion(
        memberId: Long,
        routineId: Long,
        cycleDays: Int,
    ): RoutineResDto {
        val routine = findOwnedRoutine(memberId, routineId)
        val activityKey = activityKeyFor(routineId)
        val pattern = patternService.getPattern(memberId, activityKey)
        val current = routine.toResDto(pattern)
        if (current.cycleDays == cycleDays) return current
        if (cycleDays != current.cycleSuggestion?.suggestedCycleDays && cycleDays != routine.postponementOf(pattern)?.suggestedCycleDays) {
            throw ExpectedException("지금은 없는 제안입니다. 루틴을 다시 불러와 주세요.", HttpStatus.CONFLICT)
        }
        return routine.toResDto(patternService.setUserCycle(memberId, activityKey, cycleDays))
    }

    @Transactional
    override fun rejectCycleSuggestion(
        memberId: Long,
        routineId: Long,
    ): RoutineResDto {
        val routine = findOwnedRoutine(memberId, routineId)
        val activityKey = activityKeyFor(routineId)
        val pattern = patternService.getPattern(memberId, activityKey)
        val current = routine.toResDto(pattern)
        if (current.cycleSuggestion == null && routine.postponementOf(pattern)?.suggestedCycleDays == null) return current
        return routine.toResDto(patternService.rejectCycleSuggestion(memberId, activityKey))
    }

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
    override fun advanceRoutine(
        memberId: Long,
        routineId: Long,
        days: Int,
    ): RoutineResDto {
        val routine = findOwnedRoutine(memberId, routineId)
        return routine.toResDto(patternService.advance(memberId, activityKeyFor(routineId), days))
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

    @Transactional
    override fun restoreRoutine(
        memberId: Long,
        deleted: RoutineResDto,
    ): RoutineResDto {
        // 만든 시각이 바뀌면 그전 완료를 '마지막으로 한 날'로 보고 분석에서 뺀다.
        val routine =
            routineTaskRepository.save(
                RoutineTask(
                    memberId = memberId,
                    name = deleted.name,
                    category = deleted.category,
                    createdAt = deleted.createdAt,
                    location = deleted.location,
                ),
            )
        val pattern =
            patternService.restorePattern(
                memberId = memberId,
                activityKey = activityKeyFor(requireNotNull(routine.id)),
                deleted = deleted.toPattern(),
            )
        return routine.toResDto(pattern)
    }

    private fun RoutineResDto.toPattern() =
        PatternResDto(
            activityKey = activityKeyFor(id),
            cycleDays = cycleDays,
            source = source,
            lastCompletedAt = lastCompletedAt,
            nextDueAt = nextDueAt,
            weekdays = weekdays,
            notificationEnabled = notificationEnabled,
            repeatTime = repeatTime,
        )

    @Transactional
    override fun restoreRepeat(
        memberId: Long,
        before: RoutineResDto,
    ): RoutineResDto {
        val routine = findOwnedRoutine(memberId, before.id)
        routine.name = before.name
        return routine.toResDto(patternService.restoreRepeat(memberId, before.toPattern()))
    }

    @Transactional
    override fun restoreSchedule(
        memberId: Long,
        routineId: Long,
        before: RoutineResDto,
        changedAt: Instant,
    ): RoutineResDto {
        val routine = findOwnedRoutine(memberId, routineId)
        return routine.toResDto(
            patternService.restoreSchedule(memberId, activityKeyFor(routineId), before.lastCompletedAt, before.nextDueAt, changedAt),
        )
    }

    override fun findCompletedRoutineIds(
        memberId: Long,
        from: Instant,
        to: Instant,
    ): Set<Long> = findCompletedRoutines(memberId, from, to).map { requireNotNull(it.id) }.toSet()

    override fun countCompletions(
        memberId: Long,
        from: Instant,
        to: Instant,
    ): List<RoutineCount> =
        findCompletedRoutines(memberId, from, to)
            .groupingBy { it.name }
            .eachCount()
            .map { (name, count) -> RoutineCount(name, count) }
            .sortedByDescending { it.count }

    /** 완료 한 번에 하나씩이라 여러 번 완료한 루틴은 여러 번 나온다. */
    private fun findCompletedRoutines(
        memberId: Long,
        from: Instant,
        to: Instant,
    ): List<RoutineTask> {
        val routines = routineTaskRepository.findAllByMemberId(memberId).associateBy { activityKeyFor(requireNotNull(it.id)) }
        return patternService
            .listCompletions(memberId, from, to)
            .mapNotNull { done -> routines[done.activityKey]?.takeIf { it.isActualCompletion(done.completedAt) } }
    }

    /** 분리수거는 배출일이 정해진 일이라 주기를 늘리자고 하지 않는다. */
    private fun RoutineTask.postponementOf(pattern: PatternResDto): PostponementSummary? =
        pattern.postponement?.let { if (category == RoutineCategory.RECYCLING) it.copy(suggestedCycleDays = null) else it }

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
