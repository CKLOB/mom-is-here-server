package com.cklob.momishere.domain.ai.chat

import org.springframework.data.jpa.repository.JpaRepository

interface AiConversationRepository : JpaRepository<AiConversation, Long> {
    fun existsByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): Boolean
}

interface AiMessageRepository : JpaRepository<AiMessage, Long> {
    fun findAllByConversationIdOrderByIdAsc(conversationId: Long): List<AiMessage>

    // ponytail: 최근 20개 메시지만 이력으로 보낸다. 긴 대화의 맥락이 모자라면 요약을 붙인다.
    fun findTop20ByConversationIdOrderByIdDesc(conversationId: Long): List<AiMessage>
}
