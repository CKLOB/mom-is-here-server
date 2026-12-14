package com.cklob.momishere.domain.ai.chat

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.Instant

data class SendChatMessageReqDto(
    @Schema(description = "생활 질문입니다.", example = "흰옷에 묻은 김치 국물은 어떻게 빼요?")
    @field:NotBlank(message = "질문을 입력해 주세요.")
    @field:Size(max = 1000, message = "질문은 1000자 이하여야 합니다.")
    val question: String,
    @Schema(description = "답변에 쓸 부모 클론 ID입니다. 없거나 활성 상태가 아니면 기본 AI로 답합니다.")
    val cloneId: Long? = null,
) {
    fun toServiceReqDto(
        memberId: Long,
        conversationId: Long?,
    ) = SendChatQuestionReqDto(memberId = memberId, conversationId = conversationId, question = question.trim(), cloneId = cloneId)
}

/** 서비스가 받는 질문. conversationId가 없으면 새 대화를 만든다. */
data class SendChatQuestionReqDto(
    val memberId: Long,
    val conversationId: Long?,
    val question: String,
    val cloneId: Long? = null,
)

data class QueryChatMessagesReqDto(
    val memberId: Long,
    val conversationId: Long,
)

data class FindAiAnswerReqDto(
    val memberId: Long,
    val messageId: Long,
)

data class ChatMessageResDto(
    val id: Long,
    val conversationId: Long,
    @Schema(description = "USER는 사용자 질문, ASSISTANT는 AI 답변입니다.")
    val role: ChatRole,
    @Schema(description = "질문 또는 AI가 쓴 답변입니다. 부모의 실제 발언은 familySources의 quote뿐입니다.")
    val content: String,
    @Schema(description = "답변 근거로 쓴 생활 지식 출처입니다. 일반 지식으로 답했으면 비어 있습니다.")
    val sources: List<ChatSource>,
    @Schema(description = "답변 근거로 쓴 가족 지식입니다. 부모가 승인한 실제 발언만 담습니다. 가족 지식을 쓰지 않았으면 비어 있습니다.")
    val familySources: List<FamilySource>,
    @Schema(description = "답변에서 제안한 집안일입니다. 저장되지 않습니다.")
    val suggestedTasks: List<SuggestedTask>,
    @Schema(description = "부모에게 질문을 전달하자는 AI의 제안입니다. 사용자가 승인한 뒤에만 부모 질문 API로 보냅니다. 없으면 null입니다.")
    val askParent: AskParentSuggestion?,
    val createdAt: Instant,
)

/** usableCloneIds는 지금 쓸 수 있는 클론 ID다. 그 밖의 클론을 근거로 한 가족 출처는 가린다. */
fun AiMessage.toResDto(usableCloneIds: Set<Long>) =
    ChatMessageResDto(
        id = requireNotNull(id),
        conversationId = conversationId,
        role = role,
        content = content,
        sources = sources,
        familySources = visibleFamilySources(cloneId, familySources, usableCloneIds),
        suggestedTasks = suggestedTasks,
        askParent = askParent,
        createdAt = createdAt,
    )
