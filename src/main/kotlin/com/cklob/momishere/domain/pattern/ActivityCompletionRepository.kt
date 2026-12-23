package com.cklob.momishere.domain.pattern

import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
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

    fun deleteAllByMemberIdAndActivityKeyAndCompletedAt(
        memberId: Long,
        activityKey: String,
        completedAt: Instant,
    )

    @Modifying(flushAutomatically = true)
    @Query("UPDATE ActivityCompletion c SET c.activityKey = :to WHERE c.memberId = :memberId AND c.activityKey = :from")
    fun moveTo(
        memberId: Long,
        from: String,
        to: String,
    ): Int

    /** 활동마다 최근 완료 기록을 [limit]개씩 한 번에 찾는다. */
    @Query(
        value = """
        SELECT id, member_id, activity_key, completed_at
        FROM (
            SELECT c.*, ROW_NUMBER() OVER (PARTITION BY c.activity_key ORDER BY c.completed_at DESC) AS recency
            FROM activity_completion c
            WHERE c.member_id = :memberId AND c.activity_key IN (:activityKeys)
        ) recent
        WHERE recency <= :limit
        """,
        nativeQuery = true,
    )
    fun findRecent(
        memberId: Long,
        activityKeys: Collection<String>,
        limit: Int,
    ): List<ActivityCompletion>
}
