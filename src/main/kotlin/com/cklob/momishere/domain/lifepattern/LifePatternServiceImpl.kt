package com.cklob.momishere.domain.lifepattern

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.pattern.PatternAnalysisSettingRepository
import com.cklob.momishere.domain.pattern.PatternService
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.domain.shopping.ShoppingService
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

@Service
@Transactional(readOnly = true)
class LifePatternServiceImpl(
    private val routineService: RoutineService,
    private val patternService: PatternService,
    private val calendarService: CalendarService,
    private val memberService: MemberService,
    private val shoppingService: ShoppingService,
    private val patternAnalysisSettingRepository: PatternAnalysisSettingRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) : LifePatternService {
    override fun getLifePattern(memberId: Long): LifePatternResDto {
        val setting = patternAnalysisSettingRepository.findByMemberId(memberId)
        if (setting?.enabled == false) return LifePatternResDto(enabled = false)

        val language = memberService.findLanguage(memberId)
        val today = LocalDate.now(clock)
        val records = routineService.listRoutineRecords(memberId)
        val eventCounts = countEvents(memberId, today)
        val busyDaySuggestion =
            eventCounts
                ?.takeIf { setting?.busyDayAnsweredOn != today }
                ?.let { suggestBusyDay(records, it, today, clock.zone, language) }
        return LifePatternResDto(
            enabled = true,
            calendarIntegrated = eventCounts != null,
            weekly = summarizeWeek(memberId, language),
            routines =
                records.map {
                    RoutineAnalysisResDto(
                        routineId = it.routine.id,
                        name = it.routine.name,
                        habit = analyzeHabit(it.routine.name, it.completedAt, clock.zone, language),
                        postponement = analyzePostponement(it.routine.name, it.postponement, language),
                    )
                },
            busyDay = eventCounts?.let { BusyDayResDto(today.plusDays(1), it.tomorrow, it.tomorrow >= BUSY_EVENT_COUNT) },
            suggestion =
                busyDaySuggestion
                    ?: suggestCycleChange(records, language)
                    ?: suggestRepurchase(shoppingService.listRepurchaseCandidates(memberId), language),
        )
    }

    @Transactional
    override fun updateSetting(
        memberId: Long,
        enabled: Boolean,
    ): LifePatternResDto {
        patternService.setAnalysisEnabled(memberId, enabled)
        return getLifePattern(memberId)
    }

    @Transactional
    override fun acceptBusyDay(
        memberId: Long,
        routineId: Long,
    ): LifePatternResDto {
        val today = LocalDate.now(clock)
        val current = getLifePattern(memberId)
        if (patternAnalysisSettingRepository.findByMemberId(memberId)?.busyDayAnsweredOn == today) return current
        if (current.busyDayRoutineId() != routineId) {
            throw ExpectedException("지금은 없는 제안입니다. 다시 불러와 주세요.", HttpStatus.CONFLICT)
        }
        routineService.advanceRoutine(memberId, routineId, 1)
        patternAnalysisSettingRepository.saveBusyDayAnsweredOn(memberId, today)
        return getLifePattern(memberId)
    }

    @Transactional
    override fun rejectBusyDay(memberId: Long): LifePatternResDto {
        val current = getLifePattern(memberId)
        if (current.busyDayRoutineId() == null) return current
        patternAnalysisSettingRepository.saveBusyDayAnsweredOn(memberId, LocalDate.now(clock))
        return getLifePattern(memberId)
    }

    @Transactional
    override fun acceptRepurchase(
        memberId: Long,
        purchaseId: Long,
    ): LifePatternResDto {
        if (patternAnalysisSettingRepository.findByMemberId(memberId)?.enabled == false) {
            throw ExpectedException("지금은 없는 제안입니다. 다시 불러와 주세요.", HttpStatus.CONFLICT)
        }
        shoppingService.acceptRepurchase(memberId, purchaseId)
        return getLifePattern(memberId)
    }

    @Transactional
    override fun rejectRepurchase(
        memberId: Long,
        purchaseId: Long,
    ): LifePatternResDto {
        if (patternAnalysisSettingRepository.findByMemberId(memberId)?.enabled != false) {
            shoppingService.rejectRepurchase(memberId, purchaseId)
        }
        return getLifePattern(memberId)
    }

    private fun LifePatternResDto.busyDayRoutineId(): Long? = suggestion?.takeIf { it.type == LifeSuggestionType.BUSY_DAY }?.routineId

    /** 한 주가 끝나기 전에도 견줄 수 있게 지난주는 같은 요일·시각까지만 센다. */
    private fun summarizeWeek(
        memberId: Long,
        language: MemberLanguage,
    ): WeeklySummaryResDto {
        val now = ZonedDateTime.now(clock)
        val monday = now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(clock.zone)
        val counts = routineService.countCompletions(memberId, monday.toInstant(), now.toInstant())
        val lastWeek = routineService.countCompletions(memberId, monday.minusWeeks(1).toInstant(), now.minusWeeks(1).toInstant())
        val count = counts.sumOf { it.count }
        val lastWeekCount = lastWeek.sumOf { it.count }
        return WeeklySummaryResDto(
            status = if (count == 0) AnalysisStatus.NOT_ENOUGH_RECORDS else AnalysisStatus.READY,
            count = count,
            lastWeekCount = lastWeekCount,
            routines = counts,
            message = weeklySummaryMessage(count, lastWeekCount, language),
        )
    }

    /** 캘린더 연동이나 동의가 없으면 null이다. */
    private fun countEvents(
        memberId: Long,
        today: LocalDate,
    ): EventCounts? =
        calendarService
            .findEventStartTimes(
                memberId,
                today.atStartOfDay(clock.zone).toInstant(),
                today.plusDays(2).atStartOfDay(clock.zone).toInstant(),
            )?.let { countTimedEvents(it, today, clock.zone) }
}
