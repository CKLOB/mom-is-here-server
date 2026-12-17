package com.cklob.momishere.domain.notification

import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface NotificationHistoryRepository : JpaRepository<NotificationHistory, Long> {
    fun findAllByMemberIdOrderByIdDesc(
        memberId: Long,
        pageable: Pageable,
    ): List<NotificationHistory>

    fun findAllByMemberIdAndIdLessThanOrderByIdDesc(
        memberId: Long,
        cursor: Long,
        pageable: Pageable,
    ): List<NotificationHistory>

    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): NotificationHistory?

    fun countByMemberIdAndReadAtIsNull(memberId: Long): Long

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE NotificationHistory n SET n.readAt = :readAt WHERE n.memberId = :memberId AND n.readAt IS NULL")
    fun markAllAsRead(
        memberId: Long,
        readAt: Instant,
    ): Int

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM NotificationHistory n WHERE n.createdAt < :cutoff")
    fun deleteAllByCreatedAtBefore(cutoff: Instant): Int
}
