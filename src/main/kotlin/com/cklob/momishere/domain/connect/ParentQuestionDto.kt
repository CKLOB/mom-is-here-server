package com.cklob.momishere.domain.connect

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Instant

data class AskParentReqDto(
    @field:NotNull(message = "parentMemberId는 필수입니다.")
    val parentMemberId: Long,
    @field:NotBlank(message = "질문을 입력해 주세요.")
    @field:Size(max = 1000, message = "질문은 1000자 이하여야 합니다.")
    val question: String,
    @Schema(
        description =
            "이 질문에 먼저 답한 AI 답변 메시지 ID입니다. 넘기면 AI 답변을 부모 답변과 나란히 보여줍니다. " +
                "내 일정·할 일·통화 요약 같은 생활 정보를 보고 만든 답변이면 부모에게 보내지 않고 aiAnswer가 null입니다.",
    )
    val aiMessageId: Long? = null,
)

data class AnswerParentQuestionReqDto(
    @field:NotBlank(message = "답변을 입력해 주세요.")
    @field:Size(max = 5000, message = "답변은 5000자 이하여야 합니다.")
    val answer: String,
    @Schema(description = "true면 답변을 가족 생활 팁으로 등록합니다. 답하는 부모가 동의할 때만 true로 보냅니다.")
    val addToFamilyKnowledge: Boolean = false,
)

data class ParentQuestionResDto(
    val id: Long,
    val askerMemberId: Long,
    val parentMemberId: Long,
    val question: String,
    @Schema(description = "AI 엄빠의 답변입니다. 실제 부모 답변이 아닙니다. AI 답변 없이 보낸 질문이면 null입니다.")
    val aiAnswer: String?,
    @Schema(description = "실제 부모가 직접 쓴 답변입니다. 아직 답하지 않았으면 null입니다.")
    val parentAnswer: String?,
    val answeredAt: Instant?,
    @Schema(description = "답변을 등록한 가족 생활 팁 ID입니다. 부모가 동의하지 않았으면 null입니다.")
    val familyRecipeId: Long?,
    val createdAt: Instant,
    @Schema(description = "질문 상대의 표시 이름입니다. 내가 보낸 질문이면 부모 이름, 내가 받은 질문이면 질문한 자녀 이름입니다. 연결이 끊겼으면 null입니다.")
    val displayName: String? = null,
)

fun ParentQuestion.toResDto(displayName: String? = null) =
    ParentQuestionResDto(
        id = requireNotNull(id),
        askerMemberId = askerMemberId,
        parentMemberId = parentMemberId,
        question = question,
        aiAnswer = aiAnswer,
        parentAnswer = parentAnswer,
        answeredAt = answeredAt,
        familyRecipeId = familyRecipeId,
        createdAt = createdAt,
        displayName = displayName,
    )
