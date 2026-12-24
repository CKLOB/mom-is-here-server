package com.cklob.momishere.domain.ai.chat

import com.cklob.momishere.domain.ai.action.ActionResult
import com.cklob.momishere.domain.ai.action.DeviceCapability
import com.cklob.momishere.domain.ai.action.toDeviceCapabilities
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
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
    @Schema(description = "답변에 쓸 사용자 지정 AI 페르소나 ID입니다. 본인 페르소나가 아니면 404입니다.")
    val personaId: Long? = null,
    @Schema(description = "질문마다 새로 만드는 값입니다. 같은 질문을 다시 보낼 때 같은 값을 보내면 말로 시킨 일을 두 번 하지 않습니다.")
    @field:Size(max = 64, message = "requestId는 64자 이하여야 합니다.")
    val requestId: String? = null,
    @Schema(
        description =
            "이 폰에서 할 수 있고 사용자가 설정에서 켠 일입니다. ALARM, SMS, CALL, OPEN_APP, DELIVERY_CART를 씁니다. 모두 꺼져 있으면 빈 배열을 보냅니다. " +
                "보내지 않으면 폰이 실행하는 명령을 주지 않습니다.",
    )
    @field:Size(max = 20, message = "deviceCapabilities는 20개 이하여야 합니다.")
    val deviceCapabilities: List<String>? = null,
    @Schema(description = "화면에 답할 수 있는(OPEN) 깨워주기 제안을 보여 주는 동안 한 말이면 그 제안의 ID입니다. \"응\"을 제안의 답으로 알아듣습니다. 본인 제안이 아니거나 지났으면 무시합니다.")
    val wakeUpProposalId: Long? = null,
) {
    fun toServiceReqDto(
        memberId: Long,
        conversationId: Long?,
    ) = SendChatQuestionReqDto(
        memberId = memberId,
        conversationId = conversationId,
        question = question.trim(),
        cloneId = cloneId,
        personaId = personaId,
        requestId = requestId?.takeIf { it.isNotBlank() },
        deviceCapabilities = toDeviceCapabilities(deviceCapabilities),
        wakeUpProposalId = wakeUpProposalId,
    )
}

/** 서비스가 받는 질문. conversationId가 없으면 새 대화를 만든다. */
data class SendChatQuestionReqDto(
    val memberId: Long,
    val conversationId: Long?,
    val question: String,
    val cloneId: Long? = null,
    val personaId: Long? = null,
    val requestId: String? = null,
    val deviceCapabilities: Set<DeviceCapability>? = null,
    val wakeUpProposalId: Long? = null,
)

data class QueryConversationsReqDto(
    @Schema(description = "이전 응답의 nextCursor입니다. 비어 있으면 첫 페이지부터 조회합니다.")
    val cursor: String? = null,
    @Schema(description = "페이지 크기(1~100). 기본값은 20입니다.", defaultValue = "20")
    @field:Min(1, message = "size는 1 이상이어야 합니다.")
    @field:Max(100, message = "size는 100 이하여야 합니다.")
    val size: Int = 20,
) {
    fun toServiceReqDto(memberId: Long) = ListConversationsReqDto(memberId = memberId, cursor = cursor, size = size)
}

data class ListConversationsReqDto(
    val memberId: Long,
    val cursor: String? = null,
    val size: Int = 20,
)

/** 통화가 이어받을 대화를 찾는 조건. cloneId는 이번 통화에 실제로 쓰는 부모 클론이고, 쓰지 않으면 null이다. personaId는 사용자 지정 페르소나다. */
data class FindCallHistoryReqDto(
    val memberId: Long,
    val cloneId: Long?,
    val personaId: Long? = null,
)

data class DeleteConversationReqDto(
    val memberId: Long,
    val conversationId: Long,
)

data class AiConversationSummaryResDto(
    val conversationId: Long,
    @Schema(description = "대화 제목입니다. 첫 질문을 한 줄로 정리해 잘라 만든 값입니다.")
    val title: String,
    @Schema(description = "마지막 메시지 앞부분입니다.")
    val lastMessagePreview: String,
    @Schema(description = "마지막 활동 시각(UTC ISO-8601)입니다.")
    val lastMessageAt: Instant,
    @Schema(description = "부모 클론 대화였다면 클론 ID, 기본 엄빠 대화이거나 클론이 해제·철회됐으면 null입니다.")
    val cloneId: Long?,
    @Schema(description = "마지막 AI 답변에 쓴 사용자 지정 페르소나 ID입니다. 쓰지 않았거나 페르소나를 지웠으면 null입니다.")
    val personaId: Long?,
)

data class AiConversationListResDto(
    val items: List<AiConversationSummaryResDto>,
    @Schema(description = "다음 페이지 조회에 넘길 커서입니다. 마지막 페이지면 null입니다.")
    val nextCursor: String?,
    val hasNext: Boolean,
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
    @Schema(description = "답변 근거로 쓴 출처입니다. origin이 WEB이면 웹에서 찾은 글이고 name은 비어 있습니다. 일반 지식으로 답했으면 비어 있습니다.")
    val sources: List<ChatSource>,
    @Schema(description = "답변 근거로 쓴 가족 지식입니다. 부모가 승인한 실제 발언만 담습니다. 가족 지식을 쓰지 않았으면 비어 있습니다.")
    val familySources: List<FamilySource>,
    @Schema(description = "답변에서 제안한 집안일입니다. 저장되지 않습니다.")
    val suggestedTasks: List<SuggestedTask>,
    @Schema(description = "부모에게 질문을 전달하자는 AI의 제안입니다. 사용자가 승인한 뒤에만 부모 질문 API로 보냅니다. 없으면 null입니다.")
    val askParent: AskParentSuggestion?,
    @Schema(description = "메시지가 아니라 대화의 상대입니다. 대화 목록의 personaId와 같고, 한 대화의 모든 메시지에 같은 값을 줍니다.")
    val personaId: Long?,
    val createdAt: Instant,
    @Schema(
        description =
            "이 질문으로 시킨 일의 결과입니다. 없으면 비어 있습니다. undoable이 true면 되돌리기를, status가 NEEDS_CONFIRM이고 actionId가 있으면 확인과 취소를 보여 줍니다. " +
                "다시 조회하면 지금 상태에 맞춰 줍니다.",
    )
    val actions: List<ActionResult> = emptyList(),
)

/** usableCloneIds는 지금 쓸 수 있는 클론 ID다. 해제·철회된 클론의 ID는 null로 내린다. */
fun AiConversation.toSummaryResDto(usableCloneIds: Set<Long>) =
    AiConversationSummaryResDto(
        conversationId = requireNotNull(id),
        title = title,
        lastMessagePreview = lastMessagePreview,
        lastMessageAt = lastMessageAt,
        cloneId = visibleCloneId(cloneId, usableCloneIds),
        personaId = personaId,
    )

/** usableCloneIds는 지금 쓸 수 있는 클론 ID다. 그 밖의 클론을 근거로 한 가족 출처는 가린다. personaId는 대화의 값이고, actions는 지금 상태에 맞춘 결과다. */
fun AiMessage.toResDto(
    usableCloneIds: Set<Long>,
    personaId: Long?,
    actions: List<ActionResult>,
) = ChatMessageResDto(
    id = requireNotNull(id),
    conversationId = conversationId,
    role = role,
    content = content,
    sources = sources,
    familySources = visibleFamilySources(cloneId, familySources, usableCloneIds),
    suggestedTasks = suggestedTasks,
    askParent = askParent,
    personaId = personaId,
    createdAt = createdAt,
    actions = actions,
)
