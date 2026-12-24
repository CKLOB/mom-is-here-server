package com.cklob.momishere.domain.knowhow.tip

import jakarta.persistence.LockModeType
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import java.time.Instant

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

    /** [pattern]은 공백을 뺀 제목으로 만든 likePattern이다. 제목이 짧은 것부터라 똑같은 제목이 개수에 밀려 빠지지 않는다. */
    @Query(
        """
        SELECT t FROM Tip t
        WHERE t.reviewStatus = :status AND LOWER(REPLACE(t.title, ' ', '')) LIKE :pattern ESCAPE '\'
        ORDER BY LENGTH(t.title), t.id DESC
        """,
    )
    fun findAllByTitle(
        status: TipReviewStatus,
        pattern: String,
        pageable: Pageable,
    ): List<Tip>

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

    fun findByMemberIdOrderByIdDesc(
        memberId: Long,
        pageable: Pageable,
    ): Page<Tip>

    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): Tip?

    /** 수정·신고·운영자 검토·AI 판정이 서로의 상태를 덮어쓰지 않게 줄 세운다(SELECT ... FOR UPDATE). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findLockedById(id: Long): Tip?

    /** 판정할 때가 된 새 글(검토 대기)과 신고가 쌓인 글(게시). 그사이 DB에서 직접 상태를 바꾼 팁은 나오지 않는다. */
    @Query(
        """
        SELECT t FROM Tip t
        WHERE t.nextModerationAt <= :now
          AND ((t.rechecking = false AND t.reviewStatus = PENDING) OR (t.rechecking = true AND t.reviewStatus = PUBLISHED))
        ORDER BY t.nextModerationAt
        """,
    )
    fun findDueForModeration(
        now: Instant,
        pageable: Pageable,
    ): List<Tip>
}

interface TipSaveCountProjection {
    val tipId: Long
    val saveCount: Long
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

    fun deleteAllByTipId(tipId: Long)

    @Query(
        """
        SELECT s.tipId AS tipId, COUNT(s) AS saveCount
        FROM TipSave s
        WHERE s.tipId IN :tipIds
          AND s.memberId <> :authorMemberId
        GROUP BY s.tipId
        """,
    )
    fun countByTipIdsExcludingMember(
        tipIds: Collection<Long>,
        authorMemberId: Long,
    ): List<TipSaveCountProjection>
}

interface TipReportRepository : JpaRepository<TipReport, Long> {
    fun existsByTipIdAndMemberId(
        tipId: Long,
        memberId: Long,
    ): Boolean

    fun deleteAllByTipId(tipId: Long)

    /** 글쓴이가 자기 팁을 신고한 것은 세지 않는다. */
    fun countByTipIdAndMemberIdNot(
        tipId: Long,
        authorMemberId: Long,
    ): Long
}

interface TipRejectionRepository : JpaRepository<TipRejection, Long> {
    fun countByMemberIdAndCreatedAtAfter(
        memberId: Long,
        after: Instant,
    ): Long
}
