package com.cklob.momishere.domain.schedule

import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.calendar.findDueDate
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.domain.routine.UpdateRoutineReqDto
import com.cklob.momishere.domain.routine.isFinished
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Service
@Transactional(readOnly = true)
class ScheduleServiceImpl(
    private val calendarService: CalendarService,
    private val routineService: RoutineService,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ScheduleService {
    override fun listSchedules(
        memberId: Long,
        reqDto: ScheduleListReqDto,
    ): ScheduleListResDto {
        val today = LocalDate.now(clock)
        val (from, to) = requirePeriod(reqDto, today)
        val events = calendarService.findVisibleEvents(memberId, from, to.plusDays(1))
        val completedIds =
            routineService.findCompletedRoutineIds(
                memberId,
                today.atStartOfDay(clock.zone).toInstant(),
                today.plusDays(1).atStartOfDay(clock.zone).toInstant(),
            )
        val repeats =
            routineService.listRoutines(memberId).flatMap { toSchedules(it, it.id in completedIds, from, to, today, clock.zone) }
        return ScheduleListResDto(
            calendarIntegrated = calendarService.isIntegrated(memberId),
            schedules = (events.map { it.toSchedule(clock.zone, from) } + repeats).sortedWith(scheduleOrder(clock.zone)),
        )
    }

    @Transactional
    override fun createSchedule(
        memberId: Long,
        reqDto: SaveScheduleReqDto,
    ): ScheduleResDto {
        if (reqDto.repeat == ScheduleRepeat.NONE) {
            return calendarService.addEvent(memberId, reqDto.toCreateEvent()).toSchedule(clock.zone)
        }
        return routineService.createRoutine(memberId, reqDto.toCreateRoutine(), reqDto.toRepeatDetail()).toNextSchedule()
    }

    @Transactional
    override fun updateSchedule(
        memberId: Long,
        kind: ScheduleKind,
        id: Long,
        reqDto: SaveScheduleReqDto,
    ): ScheduleResDto {
        val oneTime = kind == ScheduleKind.EVENT || findRoutine(memberId, id).oneTime
        if (oneTime != (reqDto.repeat == ScheduleRepeat.NONE)) {
            throw ExpectedException("반복 여부는 바꿀 수 없습니다. 지우고 새로 만들어 주세요.", HttpStatus.BAD_REQUEST)
        }
        if (kind == ScheduleKind.EVENT) {
            return calendarService.updateEvent(memberId, id, reqDto.toUpdateEvent()).toSchedule(clock.zone)
        }
        requireRepeatFields(reqDto)
        val update = UpdateRoutineReqDto(name = reqDto.title, cycleDays = reqDto.cycleDays, weekdays = reqDto.weekdays)
        return routineService.updateRoutine(memberId, id, update, reqDto.toRepeatDetail().takeUnless { oneTime }).toNextSchedule()
    }

    @Transactional
    override fun completeSchedule(
        memberId: Long,
        kind: ScheduleKind,
        id: Long,
    ): ScheduleResDto = changeCompletion(memberId, kind, id, clock.instant().truncatedTo(ChronoUnit.MILLIS))

    @Transactional
    override fun cancelCompletion(
        memberId: Long,
        kind: ScheduleKind,
        id: Long,
    ): ScheduleResDto = changeCompletion(memberId, kind, id, completedAt = null)

    @Transactional
    override fun deleteSchedule(
        memberId: Long,
        kind: ScheduleKind,
        id: Long,
    ) {
        if (kind == ScheduleKind.EVENT) return calendarService.deleteEvent(memberId, id)
        routineService.deleteRoutine(memberId, findRoutine(memberId, id).id)
    }

    private fun changeCompletion(
        memberId: Long,
        kind: ScheduleKind,
        id: Long,
        completedAt: Instant?,
    ): ScheduleResDto {
        if (kind != ScheduleKind.EVENT) {
            throw ExpectedException("반복하는 일정과 할 일은 /v1/routines로 완료해 주세요.", HttpStatus.BAD_REQUEST)
        }
        return calendarService.changeCompletion(memberId, id, completedAt).toSchedule(clock.zone)
    }

    private fun findRoutine(
        memberId: Long,
        id: Long,
    ): RoutineResDto =
        routineService.findRoutine(memberId, id)?.takeUnless { it.isFinished() }
            ?: throw ExpectedException("일정을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)

    private fun RoutineResDto.toNextSchedule(): ScheduleResDto {
        val today = LocalDate.now(clock)
        val due = findDueDate(this, clock.zone) ?: today
        return toSchedule(date = maxOf(due, today), overdue = due < today)
    }
}
