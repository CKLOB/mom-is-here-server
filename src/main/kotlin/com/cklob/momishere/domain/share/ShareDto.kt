package com.cklob.momishere.domain.share

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Size
import java.time.Instant

data class CreatePostReqDto(
    @field:NotBlank(message = "caption은 필수입니다.")
    @field:Size(max = 500, message = "caption은 500자 이하여야 합니다.")
    val caption: String,
    @field:NotEmpty(message = "targetMemberIds는 1명 이상이어야 합니다.")
    val targetMemberIds: List<Long>,
)

data class UpdatePostReqDto(
    @field:NotBlank(message = "caption은 필수입니다.")
    @field:Size(max = 500, message = "caption은 500자 이하여야 합니다.")
    val caption: String,
)

data class ReportPostReqDto(
    @field:NotBlank(message = "신고 사유를 입력해야 합니다.")
    @field:Size(max = 500, message = "신고 사유는 500자 이하여야 합니다.")
    val reason: String,
)

data class SharedPostReportResDto(
    val id: Long,
    val postId: Long,
    val reason: String,
    val createdAt: Instant,
)

data class UpdateTargetsReqDto(
    @field:NotEmpty(message = "targetMemberIds는 1명 이상이어야 합니다.")
    val targetMemberIds: List<Long>,
)

data class SharedPostResDto(
    val id: Long,
    val authorMemberId: Long,
    val caption: String,
    val hasImage: Boolean,
    val targetMemberIds: List<Long>,
    val createdAt: Instant,
    @Schema(description = "글 작성자의 표시 이름입니다.")
    val displayName: String? = null,
)

fun SharedPostReport.toResDto() = SharedPostReportResDto(id = requireNotNull(id), postId = postId, reason = reason, createdAt = createdAt)

fun SharedPost.toResDto(
    targetMemberIds: List<Long>,
    displayName: String? = null,
) = SharedPostResDto(
    id = requireNotNull(id),
    authorMemberId = authorMemberId,
    caption = caption,
    hasImage = imageData != null,
    targetMemberIds = targetMemberIds,
    createdAt = createdAt,
    displayName = displayName,
)

fun SharedPostSummary.toResDto(
    targetMemberIds: List<Long>,
    displayName: String? = null,
) = SharedPostResDto(
    id = id,
    authorMemberId = authorMemberId,
    caption = caption,
    hasImage = hasImage,
    targetMemberIds = targetMemberIds,
    createdAt = createdAt,
    displayName = displayName,
)
