package com.cklob.momishere.domain.ai.chat

import com.cklob.momishere.domain.ai.clone.ProfileCategory
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.Instant
import java.time.LocalDate

@Entity
@Table(name = "ai_conversation")
class AiConversation(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)

enum class ChatRole {
    USER,
    ASSISTANT,
}

@Entity
@Table(name = "ai_message")
class AiMessage(
    @Column(nullable = false)
    val conversationId: Long,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    val role: ChatRole,
    @Column(nullable = false, columnDefinition = "text")
    val content: String,
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    val sources: List<ChatSource> = emptyList(),
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    val suggestedTasks: List<SuggestedTask> = emptyList(),
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    val familySources: List<FamilySource> = emptyList(),
    val cloneId: Long? = null,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)

/** AI 답변의 근거로 쓴 공통 생활 지식의 출처. */
data class ChatSource(
    val title: String,
    val name: String,
    val url: String,
    val lastVerifiedAt: LocalDate,
)

/** AI 답변의 근거로 쓴 가족 지식. quote는 부모가 인터뷰에서 직접 하고 승인한 말이다. */
data class FamilySource(
    val category: ProfileCategory,
    val quote: String,
)

// ponytail: 제안만 돌려주고 저장하지 않는다. 작업 저장은 #14에서 다룬다.
data class SuggestedTask(
    val title: String,
)
