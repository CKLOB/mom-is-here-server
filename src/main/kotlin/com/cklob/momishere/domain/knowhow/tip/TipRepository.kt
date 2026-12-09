package com.cklob.momishere.domain.knowhow.tip

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface TipRepository : JpaRepository<Tip, Long> {
    /** [pattern]이 null이면 상태만 본다. 패턴은 likePattern으로 만든 소문자 LIKE 패턴이다. */
    @Query(
        """
        SELECT t FROM Tip t
        WHERE t.reviewStatus = :status
          AND (:pattern IS NULL OR LOWER(t.title) LIKE :pattern ESCAPE '\' OR LOWER(t.body) LIKE :pattern ESCAPE '\')
        ORDER BY t.id DESC
        """,
    )
    fun search(
        status: TipReviewStatus,
        pattern: String?,
        pageable: Pageable,
    ): Page<Tip>

    @Query(
        """
        SELECT t FROM Tip t JOIN TipSave s ON s.tipId = t.id
        WHERE s.memberId = :memberId AND t.reviewStatus = :status
        ORDER BY s.id DESC
        """,
    )
    fun findSaved(
        memberId: Long,
        status: TipReviewStatus,
        pageable: Pageable,
    ): Page<Tip>
}

interface TipSaveRepository : JpaRepository<TipSave, Long> {
    fun existsByTipIdAndMemberId(
        tipId: Long,
        memberId: Long,
    ): Boolean

    fun deleteByTipIdAndMemberId(
        tipId: Long,
        memberId: Long,
    )
}

interface TipReportRepository : JpaRepository<TipReport, Long> {
    fun existsByTipIdAndMemberId(
        tipId: Long,
        memberId: Long,
    ): Boolean
}
