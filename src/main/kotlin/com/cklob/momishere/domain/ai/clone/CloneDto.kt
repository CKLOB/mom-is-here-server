package com.cklob.momishere.domain.ai.clone

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Instant

data class RequestCloneBodyReqDto(
    @Schema(description = "부모와 맺은 연결 ID입니다. 관계가 PARENT인 연결만 쓸 수 있습니다.")
    @field:NotNull(message = "connectionId는 필수입니다.")
    val connectionId: Long?,
    @Schema(description = "부모 호칭입니다. MOM은 엄마, DAD는 아빠입니다. AI 답변이 부모 발언의 출처를 밝힐 때 씁니다.")
    @field:NotNull(message = "parentLabel은 필수입니다.")
    val parentLabel: ParentLabel?,
)

data class RequestCloneReqDto(
    val childId: Long,
    val connectionId: Long,
    val parentLabel: ParentLabel,
)

data class ListClonesReqDto(
    val memberId: Long,
)

/** 클론 하나에 대한 요청. memberId는 요청한 회원이다. */
data class CloneTargetReqDto(
    val memberId: Long,
    val cloneId: Long,
)

data class AnswerInterviewBodyReqDto(
    @Schema(description = "부모가 직접 쓴 답변입니다.", example = "빨래는 꼭 뒤집어서 빨아라. 그래야 보풀이 덜 생겨.")
    @field:NotBlank(message = "답변을 입력해 주세요.")
    @field:Size(max = 2000, message = "답변은 2000자 이하여야 합니다.")
    val answer: String,
)

data class AnswerInterviewReqDto(
    val memberId: Long,
    val cloneId: Long,
    val questionNo: Int,
    val answer: String,
)

data class ApproveProfileBodyReqDto(
    @Schema(description = "프로필 초안에서 승인할 항목 ID 목록입니다. 고르지 않은 항목은 버립니다.")
    @field:NotEmpty(message = "승인할 항목을 하나 이상 골라 주세요.")
    val itemIds: List<Int>,
)

data class ApproveProfileReqDto(
    val memberId: Long,
    val cloneId: Long,
    val itemIds: List<Int>,
)

data class SetCloneEnabledBodyReqDto(
    @Schema(description = "AI 답변에 쓸지입니다. false면 끄고 true면 다시 켭니다.")
    @field:NotNull(message = "enabled는 필수입니다.")
    val enabled: Boolean?,
)

data class SetCloneEnabledReqDto(
    val memberId: Long,
    val cloneId: Long,
    val enabled: Boolean,
)

data class FindUsableProfileReqDto(
    val childId: Long,
    val cloneId: Long,
)

data class CloneResDto(
    val id: Long,
    val childMemberId: Long,
    val parentMemberId: Long,
    @Schema(description = "부모 호칭입니다. MOM은 엄마, DAD는 아빠입니다.")
    val parentLabel: ParentLabel,
    val status: CloneStatus,
    val createdAt: Instant,
    val updatedAt: Instant,
    @Schema(description = "부모가 사용을 켜 두었는지입니다. false면 status가 ACTIVE여도 AI 답변에 쓰지 않습니다.")
    val enabled: Boolean = true,
)

data class InterviewQuestionResDto(
    val no: Int,
    val category: ProfileCategory,
    val question: String,
    @Schema(description = "부모가 쓴 답변입니다. 아직 답하지 않았으면 null입니다.")
    val answer: String?,
    @Schema(description = "활성 클론에 더했거나 고친 뒤 아직 승인하지 않은 답변인지입니다.")
    val pending: Boolean = false,
)

data class CloneInterviewResDto(
    val cloneId: Long,
    val status: CloneStatus,
    val questions: List<InterviewQuestionResDto>,
)

data class CloneProfileItemResDto(
    val id: Int,
    val category: ProfileCategory,
    @Schema(description = "부모 답변에서 그대로 옮긴 구절입니다. 부모의 실제 발언입니다.")
    val quote: String,
    @Schema(description = "AI가 쓴 요약입니다. 부모의 발언이 아닙니다.")
    val aiSummary: String,
    val questionNo: Int,
)

data class CloneProfileResDto(
    val cloneId: Long,
    val status: CloneStatus,
    @Schema(description = "부모가 검토할 초안입니다.")
    val draftItems: List<CloneProfileItemResDto>,
    @Schema(description = "부모가 승인해 AI 답변에 쓰는 항목입니다.")
    val approvedItems: List<CloneProfileItemResDto>,
)

fun ParentClone.toResDto() =
    CloneResDto(
        id = requireNotNull(id),
        childMemberId = childId,
        parentMemberId = parentId,
        parentLabel = parentLabel,
        status = status,
        createdAt = createdAt,
        updatedAt = updatedAt,
        enabled = pausedAt == null,
    )

fun ParentClone.toProfileResDto() =
    CloneProfileResDto(
        cloneId = requireNotNull(id),
        status = status,
        draftItems = draftProfile.map { it.toResDto() },
        approvedItems = approvedProfile.map { it.toResDto() },
    )

fun CloneProfileItem.toResDto() =
    CloneProfileItemResDto(id = id, category = category, quote = quote, aiSummary = summary, questionNo = questionNo)

/** 지금 쓸 수 있는 클론의 부모와 승인된 프로필. */
data class UsableClone(
    val parentId: Long,
    val parentLabel: ParentLabel,
    val profile: List<CloneProfileItem>,
)
