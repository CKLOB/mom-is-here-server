package com.cklob.momishere.domain.share

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

private const val SELECT_SUMMARY =
    "SELECT new com.cklob.momishere.domain.share.SharedPostSummary(" +
        "p.id, p.authorMemberId, p.caption, p.imageData IS NOT NULL, p.createdAt) FROM SharedPost p "

interface SharedPostRepository : JpaRepository<SharedPost, Long> {
    @Query(SELECT_SUMMARY + "WHERE p.authorMemberId = :authorMemberId")
    fun findSummariesByAuthorMemberId(
        @Param("authorMemberId") authorMemberId: Long,
    ): List<SharedPostSummary>

    @Query(SELECT_SUMMARY + "WHERE p.id IN :ids")
    fun findSummariesByIdIn(
        @Param("ids") ids: Collection<Long>,
    ): List<SharedPostSummary>
}

/** 사진 바이트를 뺀 글. 사진은 최대 5MB라서 있는지만 읽는다. */
data class SharedPostSummary(
    val id: Long,
    val authorMemberId: Long,
    val caption: String,
    val hasImage: Boolean,
    val createdAt: Instant,
)
