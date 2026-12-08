package com.cklob.momishere.domain.pattern

import org.springframework.data.jpa.repository.JpaRepository

interface ActivityPatternRepository : JpaRepository<ActivityPattern, Long> {
    fun findByMemberIdAndActivityKey(
        memberId: Long,
        activityKey: String,
    ): ActivityPattern?
}
