package com.cklob.momishere.domain.ai.call

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

// 트랜잭션 밖에서 부르는 조회와 수정이라 메서드마다 짧은 트랜잭션을 둔다.
@Transactional
interface AiCallMemoRepository : JpaRepository<AiCallMemo, Long> {
    @Transactional(readOnly = true)
    fun findTop50BySummaryIsNullOrderByCreatedAtAsc(): List<AiCallMemo>

    @Transactional(readOnly = true)
    fun findTop3ByMemberIdAndSummaryIsNullOrderByCreatedAtDesc(memberId: Long): List<AiCallMemo>

    @Transactional(readOnly = true)
    fun findTop50ByMemberIdAndSummaryIsNotNullAndCreatedAtAfterOrderByCreatedAtDesc(
        memberId: Long,
        createdAt: Instant,
    ): List<AiCallMemo>

    /** 가져오는 동안 지웠거나 다른 요청이 먼저 채웠으면 아무것도 하지 않는다. */
    @Modifying
    @Query(
        """
        UPDATE AiCallMemo m
        SET m.summary = :summary, m.decisions = :decisions, m.familyItemIds = :familyItemIds
        WHERE m.callId = :callId AND m.summary IS NULL
        """,
    )
    fun fill(
        callId: Long,
        summary: String,
        decisions: List<String>,
        familyItemIds: List<Long>?,
    ): Int

    /** [ids]는 JSON 배열이다. 한 통화에서 여러 번 불러도 서로 덮어쓰지 않게 이어 붙인다. 근거를 모르는 요약(null)은 그대로 null이다. */
    @Modifying
    @Query(
        value = """
        UPDATE ai_call_memo
        SET family_item_ids = family_item_ids || CAST(:ids AS jsonb)
        WHERE call_id = :callId AND summary IS NULL
        """,
        nativeQuery = true,
    )
    fun addFamilyItemIds(
        callId: Long,
        ids: String,
    ): Int

    @Modifying
    @Query("DELETE FROM AiCallMemo m WHERE m.callId = :callId AND m.summary IS NULL")
    fun deletePending(callId: Long): Int

    @Modifying
    @Query("DELETE FROM AiCallMemo m WHERE m.callId = :callId AND m.memberId = :memberId")
    fun deleteOwned(
        callId: Long,
        memberId: Long,
    ): Int

    @Modifying
    @Query("DELETE FROM AiCallMemo m WHERE m.createdAt < :expiredAt OR (m.summary IS NULL AND m.createdAt < :giveUpAt)")
    fun deleteOld(
        expiredAt: Instant,
        giveUpAt: Instant,
    ): Int
}
