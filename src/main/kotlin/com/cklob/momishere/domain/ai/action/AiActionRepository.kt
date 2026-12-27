package com.cklob.momishere.domain.ai.action

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

interface AiActionRepository : JpaRepository<AiAction, Long> {
    /** 트랜잭션이 끝날 때까지 같은 회원의 실행, 확인, 되돌리기를 줄 세운다. */
    @Query(value = "SELECT CAST(pg_advisory_xact_lock(hashtextextended('ai-action:' || :memberId, 0)) AS text)", nativeQuery = true)
    fun lockByMemberId(memberId: Long): String?

    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): AiAction?

    fun findAllByMemberIdAndStateOrderById(
        memberId: Long,
        state: AiActionState,
    ): List<AiAction>

    fun findAllByStateOrderById(state: AiActionState): List<AiAction>

    fun findAllByMemberIdAndKind(
        memberId: Long,
        kind: ActionKind,
    ): List<AiAction>

    fun findAllByMemberIdAndIdIn(
        memberId: Long,
        ids: Collection<Long>,
    ): List<AiAction>

    fun findFirstByMemberIdAndExecutedAtLessThanOrderByExecutedAtDesc(
        memberId: Long,
        before: Instant,
    ): AiAction?

    fun findAllByMemberIdAndExecutedAtOrderByIdDesc(
        memberId: Long,
        executedAt: Instant,
    ): List<AiAction>

    /** 시작했다고 답하고 아직 만들지 않은 생활 가이드. 24시간이 지난 기록은 지우므로 표가 작아 색인 없이 찾는다. */
    @Query(
        value = """
            SELECT * FROM ai_action
            WHERE kind = 'ADD_GUIDE' AND state = 'DONE' AND detail -> 'steps' -> 0 ->> 'after' IS NULL
            ORDER BY id LIMIT :limit
        """,
        nativeQuery = true,
    )
    fun findAllUnfinishedGuides(limit: Int): List<AiAction>

    @Transactional
    @Modifying
    @Query("UPDATE AiAction a SET a.state = 'CANCELED', a.detail = NULL WHERE a.state = 'PENDING' AND a.createdAt < :before")
    fun cancelPendingCreatedBefore(before: Instant): Int
}

interface AiActionRequestRepository : JpaRepository<AiActionRequest, Long> {
    fun findByMemberIdAndRequestKey(
        memberId: Long,
        requestKey: String,
    ): AiActionRequest?

    /** 실행 기록(ai_action)도 외래 키로 함께 지워진다. */
    @Transactional
    @Modifying
    @Query("DELETE FROM AiActionRequest r WHERE r.createdAt < :before")
    fun deleteAllCreatedBefore(before: Instant): Int
}
