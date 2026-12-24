package com.cklob.momishere.domain.ai.chat

import com.cklob.momishere.domain.ai.action.ActionResult
import com.cklob.momishere.domain.ai.action.AiActionService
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
    @Column(nullable = false, length = 100)
    var title: String = "",
    @Column(nullable = false, length = 150)
    var lastMessagePreview: String = "",
    @Column(nullable = false)
    var lastMessageAt: Instant = Instant.now(),
    var cloneId: Long? = null,
    /** 마지막 AI 답변에 쓴 사용자 지정 페르소나. 답변마다 남기는 [AiMessage.counterpart]와 달리 페르소나를 지우면 null이 된다. */
    var personaId: Long? = null,
    @Column(nullable = false)
    val createdAt: Instant = lastMessageAt,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
) {
    fun recordActivity(
        questionTitle: String,
        lastMessagePreview: String,
        lastMessageAt: Instant,
        cloneId: Long?,
        personaId: Long?,
    ) {
        if (this.title.isBlank()) {
            this.title = questionTitle
        }
        this.lastMessagePreview = lastMessagePreview
        this.lastMessageAt = lastMessageAt
        this.cloneId = cloneId
        this.personaId = personaId
    }
}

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
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    val askParent: AskParentSuggestion? = null,
    /** 답변한 상대([toCounterpart]). 다른 상대의 말이 섞였을 수 있으면 앞에 [MIXED_PREFIX]를 붙인다. 이 값이 없던 때의 답변과 사용자 질문은 null이다. */
    @Column(length = 60)
    val counterpart: String? = null,
    /** 회원의 생활 정보나 지난 통화 요약을 넣고 만든 답변인지. true면 부모에게 보내는 질문에 붙이지 않는다. */
    @Column(nullable = false)
    val personal: Boolean = false,
    /** 근거로 쓴 가족 팁·레시피 ID. 이어받은 이전 답변의 근거도 넣는다. 사용자 질문과 이 값이 없던 때의 답변은 null이다. 앱에는 주지 않는다. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    val familyItemIds: List<Long>? = null,
    /** 이 답변을 만들 때 실행한 결과. 실행한 때의 값이라, 보여 줄 때는 지금 상태에 맞춘다([AiActionService.refresh]). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    val actions: List<ActionResult> = emptyList(),
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)

enum class SourceOrigin {
    COMMON,
    FAMILY,

    /** 답할 때 웹에서 찾은 글. 앱이 url을 그대로 연다. */
    WEB,
}

/** AI 답변의 근거로 쓴 공통 생활 지식, 가족이 승인한 팁·레시피, 웹에서 찾은 글의 출처. 새 답변은 확인 날짜를 받지 못해 null이다. */
data class ChatSource(
    val title: String,
    val name: String,
    val url: String,
    val lastVerifiedAt: LocalDate? = null,
    val origin: SourceOrigin = SourceOrigin.COMMON,
)

/** AI 답변의 근거로 쓴 가족 지식. quote는 부모가 인터뷰에서 직접 하고 승인한 말이다. */
data class FamilySource(
    val category: ProfileCategory,
    val quote: String,
)

// ponytail: 제안만 돌려주고 작업으로 저장하지 않는다. 작업 저장은 #14에서 다룬다.
data class SuggestedTask(
    val title: String,
    /** 답변에 나온 시점 표현 그대로다. 날짜 계산은 하지 않는다. */
    val dueHint: String? = null,
)

/** 실제 부모에게 질문을 전달하자는 AI의 제안. 사용자가 승인한 뒤에만 보낸다. */
data class AskParentSuggestion(
    val question: String,
    val reason: String,
)
