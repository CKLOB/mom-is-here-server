package com.cklob.momishere.domain.pattern

import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

@Service
@Transactional(readOnly = true)
class PatternServiceImpl(
    private val activityPatternRepository: ActivityPatternRepository,
    private val activityCompletionRepository: ActivityCompletionRepository,
    private val activityPostponementRepository: ActivityPostponementRepository,
    private val patternAnalysisSettingRepository: PatternAnalysisSettingRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) : PatternService {
    override fun listCompletions(
        memberId: Long,
        from: Instant,
        to: Instant,
    ): List<CompletedActivity> =
        activityCompletionRepository
            .findAllByMemberIdAndCompletedAtGreaterThanEqualAndCompletedAtLessThanEqual(memberId, from, to)
            .map { CompletedActivity(it.activityKey, it.completedAt) }

    @Transactional
    override fun setAnalysisEnabled(
        memberId: Long,
        enabled: Boolean,
    ) {
        patternAnalysisSettingRepository.saveEnabled(memberId, enabled)
        if (!enabled) activityPostponementRepository.deleteAllByMemberId(memberId)
    }

    @Transactional
    override fun recordCompletion(
        memberId: Long,
        activityKey: String,
        completedAt: Instant,
    ): PatternResDto {
        val pattern = findOrCreatePattern(memberId, activityKey)
        // 한 번만 할 일은 두 번 눌러도 완료 기록이 하나다.
        if (pattern.isOneTime() && pattern.nextDueAt == null) return toResDto(pattern)
        activityCompletionRepository.save(ActivityCompletion(memberId = memberId, activityKey = activityKey, completedAt = completedAt))

        val cycleDays =
            if (pattern.source == CycleSource.OBSERVED) {
                pattern.cycleDays
            } else {
                val recent =
                    activityCompletionRepository
                        .findAllByMemberIdAndActivityKeyOrderByCompletedAtDesc(memberId, activityKey, PageRequest.of(0, ESTIMATION_WINDOW))
                        .map { it.completedAt }
                estimateCycleDays(recent) ?: pattern.cycleDays
            }

        pattern.cycleDays = cycleDays
        pattern.lastCompletedAt = completedAt
        pattern.nextDueAt =
            pattern.weekdays?.let {
                // 지난 완료를 나중에 적어도 이미 지나간 요일로 돌아가지 않는다.
                nextWeekdayDueAt(
                    it,
                    maxOf(dateOf(completedAt).plusDays(1), LocalDate.now(clock)),
                    clock.zone,
                    pattern.repeatTime ?: DAY_DUE_TIME,
                )
            } ?: cycleDays?.let { pattern.atRepeatTime(nextDueAt(completedAt, it)) }
        return save(pattern)
    }

    @Transactional
    override fun setUserCycle(
        memberId: Long,
        activityKey: String,
        cycleDays: Int,
    ): PatternResDto {
        val pattern = findOrCreatePattern(memberId, activityKey)
        val keepsDueAt = pattern.isOneTime() && pattern.nextDueAt != null
        pattern.source = CycleSource.OBSERVED
        pattern.cycleDays = cycleDays
        pattern.weekdays = null
        pattern.cycleDecidedAt = clock.instant()
        // 아직 하지 않은 한 번만 할 일을 반복으로 바꾸면 정해 둔 날이 첫 예정일이다.
        if (keepsDueAt) return save(pattern)
        // 처음 주기를 정하는 시점이면 지금을 기준으로 다음 예정일을 바로 계산한다.
        if (pattern.lastCompletedAt == null) pattern.lastCompletedAt = clock.instant()
        pattern.nextDueAt = pattern.lastCompletedAt?.let { pattern.atRepeatTime(nextDueAt(it, cycleDays)) }
        return save(pattern)
    }

    @Transactional
    override fun setWeekdays(
        memberId: Long,
        activityKey: String,
        weekdays: Set<DayOfWeek>,
    ): PatternResDto {
        val pattern = findOrCreatePattern(memberId, activityKey)
        pattern.source = CycleSource.OBSERVED
        pattern.cycleDays = null
        pattern.weekdays = weekdays
        // lastCompletedAt은 주기를 처음 정한 시각일 수도 있어 실제 완료 기록으로 오늘 했는지 본다.
        val today = LocalDate.now(clock)
        val doneToday = findRecentCompletions(memberId, listOf(activityKey))[activityKey].orEmpty().any { dateOf(it) == today }
        val time = pattern.repeatTime ?: DAY_DUE_TIME
        val skipToday = doneToday || !LocalTime.now(clock).isBefore(time)
        pattern.nextDueAt = nextWeekdayDueAt(weekdays, if (skipToday) today.plusDays(1) else today, clock.zone, time)
        return save(pattern)
    }

    @Transactional
    override fun setOnce(
        memberId: Long,
        activityKey: String,
        dueOn: LocalDate,
    ): PatternResDto {
        val pattern = findOrCreatePattern(memberId, activityKey)
        pattern.source = CycleSource.OBSERVED
        pattern.cycleDays = null
        pattern.weekdays = null
        pattern.nextDueAt = dueOn.atTime(DAY_DUE_TIME).atZone(clock.zone).toInstant()
        return save(pattern)
    }

    @Transactional
    override fun setRepeatTime(
        memberId: Long,
        activityKey: String,
        repeatTime: LocalTime?,
    ): PatternResDto {
        val pattern = findOrCreatePattern(memberId, activityKey)
        pattern.repeatTime = repeatTime
        // 시각을 지우면 처음부터 정하지 않은 것과 같은 시각으로 돌린다.
        val time =
            repeatTime
                ?: pattern.lastCompletedAt
                    ?.takeIf { pattern.weekdays == null }
                    ?.atZone(clock.zone)
                    ?.toLocalTime()
                ?: DAY_DUE_TIME
        pattern.nextDueAt = pattern.nextDueAt?.let { atTime(it, time) }
        return save(pattern)
    }

    @Transactional
    override fun setNotificationEnabled(
        memberId: Long,
        activityKey: String,
        enabled: Boolean,
    ): PatternResDto {
        val pattern = findOrCreatePattern(memberId, activityKey)
        pattern.notificationEnabled = enabled
        return save(pattern)
    }

    @Transactional
    override fun rejectCycleSuggestion(
        memberId: Long,
        activityKey: String,
    ): PatternResDto {
        val pattern = findOrCreatePattern(memberId, activityKey)
        pattern.cycleDecidedAt = clock.instant()
        return save(pattern)
    }

    override fun getPattern(
        memberId: Long,
        activityKey: String,
    ): PatternResDto = toResDto(findOrCreatePattern(memberId, activityKey))

    override fun getPatterns(
        memberId: Long,
        activityKeys: Collection<String>,
    ): Map<String, PatternResDto> {
        if (activityKeys.isEmpty()) return emptyMap()
        val patterns =
            activityPatternRepository
                .findAllByMemberIdAndActivityKeyIn(memberId, activityKeys)
                .associateBy { it.activityKey }
        return toResDtos(memberId, activityKeys.map { patterns[it] ?: ActivityPattern(memberId, it) }).associateBy { it.activityKey }
    }

    @Transactional
    override fun postpone(
        memberId: Long,
        activityKey: String,
        days: Int,
    ): PatternResDto {
        val pattern = findOrCreatePattern(memberId, activityKey)
        // 이미 밀린 예정일에서 미루면 여전히 밀린 상태일 수 있어 지금부터 센다.
        val now = clock.instant()
        pattern.nextDueAt = pattern.atRepeatTime(nextDueAt(maxOf(pattern.nextDueAt ?: now, now), days))
        if (isAnalysisEnabled(memberId)) {
            activityPostponementRepository.save(
                ActivityPostponement(memberId = memberId, activityKey = activityKey, postponedAt = now, days = days),
            )
        }
        return save(pattern)
    }

    @Transactional
    override fun advance(
        memberId: Long,
        activityKey: String,
        days: Int,
    ): PatternResDto {
        val pattern = findOrCreatePattern(memberId, activityKey)
        pattern.nextDueAt = pattern.nextDueAt?.minus(days.toLong(), ChronoUnit.DAYS)
        return save(pattern)
    }

    @Transactional
    override fun deletePattern(
        memberId: Long,
        activityKey: String,
    ) {
        activityPatternRepository.findByMemberIdAndActivityKey(memberId, activityKey)?.let { activityPatternRepository.delete(it) }
        activityPostponementRepository.deleteAllByMemberIdAndActivityKey(memberId, activityKey)
    }

    @Transactional
    override fun restorePattern(
        memberId: Long,
        activityKey: String,
        deleted: PatternResDto,
    ): PatternResDto {
        activityCompletionRepository.moveTo(memberId, deleted.activityKey, activityKey)
        return save(
            ActivityPattern(
                memberId = memberId,
                activityKey = activityKey,
                cycleDays = deleted.cycleDays,
                source = deleted.source,
                lastCompletedAt = deleted.lastCompletedAt,
                nextDueAt = deleted.nextDueAt,
                weekdays = deleted.weekdays.toSet().ifEmpty { null },
                notificationEnabled = deleted.notificationEnabled,
                // 전에 답한 주기 제안을 바로 다시 꺼내지 않는다.
                cycleDecidedAt = clock.instant(),
                repeatTime = deleted.repeatTime,
            ),
        )
    }

    @Transactional
    override fun restoreSchedule(
        memberId: Long,
        activityKey: String,
        lastCompletedAt: Instant?,
        nextDueAt: Instant?,
        changedAt: Instant,
    ): PatternResDto {
        val pattern = findOrCreatePattern(memberId, activityKey)
        val completedAt = pattern.lastCompletedAt
        // 마지막 완료가 달라졌으면 되돌릴 일은 완료고, 그대로면 미루기다.
        if (completedAt != null && completedAt != lastCompletedAt) {
            activityCompletionRepository.deleteAllByMemberIdAndActivityKeyAndCompletedAt(memberId, activityKey, completedAt)
        } else {
            activityPostponementRepository.deleteAllByMemberIdAndActivityKeyAndPostponedAtGreaterThanEqual(memberId, activityKey, changedAt)
        }
        pattern.lastCompletedAt = lastCompletedAt
        pattern.nextDueAt = nextDueAt
        return save(pattern)
    }

    @Transactional
    override fun restoreRepeat(
        memberId: Long,
        before: PatternResDto,
    ): PatternResDto {
        val pattern = findOrCreatePattern(memberId, before.activityKey)
        pattern.source = before.source
        pattern.cycleDays = before.cycleDays
        pattern.weekdays = before.weekdays.toSet().ifEmpty { null }
        pattern.repeatTime = before.repeatTime
        pattern.lastCompletedAt = before.lastCompletedAt
        pattern.nextDueAt = before.nextDueAt
        return save(pattern)
    }

    private fun findOrCreatePattern(
        memberId: Long,
        activityKey: String,
    ) = activityPatternRepository.findByMemberIdAndActivityKey(memberId, activityKey)
        ?: ActivityPattern(memberId = memberId, activityKey = activityKey)

    private fun save(pattern: ActivityPattern): PatternResDto {
        pattern.updatedAt = clock.instant()
        return toResDto(activityPatternRepository.save(pattern))
    }

    private fun toResDto(pattern: ActivityPattern): PatternResDto = toResDtos(pattern.memberId, listOf(pattern)).single()

    private fun toResDtos(
        memberId: Long,
        patterns: List<ActivityPattern>,
    ): List<PatternResDto> {
        val activityKeys = patterns.map { it.activityKey }
        val now = clock.instant()
        val completions = findRecentCompletions(memberId, activityKeys)
        val postponements =
            if (isAnalysisEnabled(memberId)) {
                activityPostponementRepository
                    .findAllByMemberIdAndActivityKeyInAndPostponedAtGreaterThanEqual(
                        memberId,
                        activityKeys,
                        now.minus(POSTPONEMENT_WINDOW_DAYS, ChronoUnit.DAYS),
                    ).groupBy { it.activityKey }
            } else {
                null
            }
        return patterns.map {
            it.toResDto(completions[it.activityKey].orEmpty(), postponements?.let { all -> all[it.activityKey].orEmpty() }, now, clock.zone)
        }
    }

    private fun isAnalysisEnabled(memberId: Long): Boolean = patternAnalysisSettingRepository.findByMemberId(memberId)?.enabled ?: true

    private fun findRecentCompletions(
        memberId: Long,
        activityKeys: Collection<String>,
    ): Map<String, List<Instant>> =
        activityCompletionRepository
            .findRecent(memberId, activityKeys, ESTIMATION_WINDOW)
            .groupBy({ it.activityKey }, { it.completedAt })

    /** 정한 시각이 있으면 그날의 그 시각, 없으면 그대로다. */
    private fun ActivityPattern.atRepeatTime(dueAt: Instant): Instant = repeatTime?.let { atTime(dueAt, it) } ?: dueAt

    private fun atTime(
        instant: Instant,
        time: LocalTime,
    ): Instant = dateOf(instant).atTime(time).atZone(clock.zone).toInstant()

    private fun dateOf(instant: Instant): LocalDate = instant.atZone(clock.zone).toLocalDate()
}
