package com.cklob.momishere.domain.ai.chat

import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface AiConversationRepository : JpaRepository<AiConversation, Long> {
    fun existsByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): Boolean

    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): AiConversation?

    @Query(
        """
        SELECT c FROM AiConversation c
        WHERE c.memberId = :memberId
          AND c.lastMessageAt >= :cutoff
        ORDER BY c.lastMessageAt DESC, c.id DESC
        """,
    )
    fun findRecentByMemberId(
        memberId: Long,
        cutoff: Instant,
        pageable: Pageable,
    ): List<AiConversation>

    @Query(
        """
        SELECT c FROM AiConversation c
        WHERE c.memberId = :memberId
          AND c.lastMessageAt >= :cutoff
          AND (c.lastMessageAt < :cursorAt OR (c.lastMessageAt = :cursorAt AND c.id < :cursorId))
        ORDER BY c.lastMessageAt DESC, c.id DESC
        """,
    )
    fun findRecentByMemberIdBeforeCursor(
        memberId: Long,
        cutoff: Instant,
        cursorAt: Instant,
        cursorId: Long,
        pageable: Pageable,
    ): List<AiConversation>

    // 부모 클론 없이 나눈 대화는 cloneId가 null이라 IS NOT DISTINCT FROM으로 비교한다.
    @Query(
        """
        SELECT c FROM AiConversation c
        WHERE c.memberId = :memberId
          AND c.cloneId IS NOT DISTINCT FROM :cloneId
          AND c.lastMessageAt >= :cutoff
        ORDER BY c.lastMessageAt DESC, c.id DESC
        LIMIT 1
        """,
    )
    fun findLatestWithClone(
        memberId: Long,
        cloneId: Long?,
        cutoff: Instant,
    ): AiConversation?
}

/** AI 답변의 상대만 읽는다. 본문은 읽지 않는다. */
interface AnswerOrigin {
    val cloneId: Long?
    val counterpart: String?
}

/** 가족 근거 ID를 남기기 전의 답변. 본문은 읽지 않는다. */
interface UntrackedAnswer {
    val id: Long
    val sources: List<ChatSource>
}

interface AiMessageRepository : JpaRepository<AiMessage, Long> {
    fun findAllByConversationIdOrderByIdAsc(conversationId: Long): List<AiMessage>

    fun findFirstByConversationIdOrderByIdDesc(conversationId: Long): AiMessage?

    // ponytail: 최근 20개 메시지만 이력으로 보낸다. 긴 대화의 맥락이 모자라면 요약을 붙인다.
    fun findTop20ByConversationIdOrderByIdDesc(conversationId: Long): List<AiMessage>

    // ponytail: 대화의 모든 답변에서 상대만 읽는다. 대화 하나가 수만 건이 되면 DISTINCT 쿼리로 바꾼다.
    fun findAllByConversationIdAndRole(
        conversationId: Long,
        role: ChatRole,
    ): List<AnswerOrigin>

    fun findAllByConversationIdAndRoleAndFamilyItemIdsIsNullOrderByIdAsc(
        conversationId: Long,
        role: ChatRole,
    ): List<UntrackedAnswer>

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM AiMessage m WHERE m.conversationId = :conversationId")
    fun deleteAllByConversationId(conversationId: Long): Int
}
