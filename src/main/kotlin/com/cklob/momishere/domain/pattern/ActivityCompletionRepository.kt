package com.cklob.momishere.domain.pattern

import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

interface ActivityCompletionRepository : JpaRepository<ActivityCompletion, Long> {
    fun findAllByMemberIdAndActivityKeyOrderByCompletedAtDesc(
        memberId: Long,
        activityKey: String,
        pageable: Pageable,
    ): List<ActivityCompletion>

    fun findAllByMemberIdAndCompletedAtGreaterThanEqualAndCompletedAtLessThanEqual(
        memberId: Long,
        from: Instant,
        to: Instant,
    ): List<ActivityCompletion>
}
