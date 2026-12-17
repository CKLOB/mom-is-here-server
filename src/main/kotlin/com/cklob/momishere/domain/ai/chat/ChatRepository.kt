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
}

interface AiMessageRepository : JpaRepository<AiMessage, Long> {
    fun findAllByConversationIdOrderByIdAsc(conversationId: Long): List<AiMessage>

    // ponytail: 최근 20개 메시지만 이력으로 보낸다. 긴 대화의 맥락이 모자라면 요약을 붙인다.
    fun findTop20ByConversationIdOrderByIdDesc(conversationId: Long): List<AiMessage>

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM AiMessage m WHERE m.conversationId = :conversationId")
    fun deleteAllByConversationId(conversationId: Long): Int
}
