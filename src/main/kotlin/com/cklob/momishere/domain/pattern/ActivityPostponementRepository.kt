package com.cklob.momishere.domain.pattern

import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

interface ActivityPostponementRepository : JpaRepository<ActivityPostponement, Long> {
    fun findAllByMemberIdAndActivityKeyInAndPostponedAtGreaterThanEqual(
        memberId: Long,
        activityKeys: Collection<String>,
        from: Instant,
    ): List<ActivityPostponement>

    fun deleteAllByMemberId(memberId: Long)

    fun deleteAllByMemberIdAndActivityKeyAndPostponedAtGreaterThanEqual(
        memberId: Long,
        activityKey: String,
        from: Instant,
    )

    fun deleteAllByMemberIdAndActivityKey(
        memberId: Long,
        activityKey: String,
    )
}
