package com.cklob.momishere.domain.share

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
)

fun SharedPost.toResDto(targetMemberIds: List<Long>) =
    SharedPostResDto(
        id = requireNotNull(id),
        authorMemberId = authorMemberId,
        caption = caption,
        hasImage = imageData != null,
        targetMemberIds = targetMemberIds,
        createdAt = createdAt,
    )
