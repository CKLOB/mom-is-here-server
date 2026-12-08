package com.cklob.momishere.domain.pattern

import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
@Transactional(readOnly = true)
class PatternServiceImpl(
    private val activityPatternRepository: ActivityPatternRepository,
    private val activityCompletionRepository: ActivityCompletionRepository,
) : PatternService {
    @Transactional
    override fun recordCompletion(
        memberId: Long,
        activityKey: String,
        completedAt: Instant,
    ): PatternResDto {
        activityCompletionRepository.save(ActivityCompletion(memberId = memberId, activityKey = activityKey, completedAt = completedAt))
        val pattern = findOrCreatePattern(memberId, activityKey)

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
        pattern.nextDueAt = cycleDays?.let { nextDueAt(completedAt, it) }
        pattern.updatedAt = Instant.now()
        return activityPatternRepository.save(pattern).toResDto()
    }

    @Transactional
    override fun setUserCycle(
        memberId: Long,
        activityKey: String,
        cycleDays: Int,
    ): PatternResDto {
        val pattern = findOrCreatePattern(memberId, activityKey)
        pattern.source = CycleSource.OBSERVED
        pattern.cycleDays = cycleDays
        pattern.nextDueAt = pattern.lastCompletedAt?.let { nextDueAt(it, cycleDays) }
        pattern.updatedAt = Instant.now()
        return activityPatternRepository.save(pattern).toResDto()
    }

    override fun getPattern(
        memberId: Long,
        activityKey: String,
    ): PatternResDto =
        (activityPatternRepository.findByMemberIdAndActivityKey(memberId, activityKey) ?: ActivityPattern(memberId, activityKey))
            .toResDto()

    private fun findOrCreatePattern(
        memberId: Long,
        activityKey: String,
    ) = activityPatternRepository.findByMemberIdAndActivityKey(memberId, activityKey)
        ?: ActivityPattern(memberId = memberId, activityKey = activityKey)
}
