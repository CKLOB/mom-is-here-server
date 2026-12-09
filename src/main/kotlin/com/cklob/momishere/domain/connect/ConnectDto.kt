package com.cklob.momishere.domain.connect

import jakarta.validation.constraints.NotNull
import java.time.Instant

data class CreateInviteReqDto(
    @field:NotNull(message = "relationType은 필수입니다.")
    val relationType: RelationType,
)

data class InviteResDto(
    val code: String,
    val relationType: RelationType,
    val status: InviteStatus,
    val expiresAt: Instant,
)

data class UpdateSharePermissionReqDto(
    val canShareDaily: Boolean,
)

data class ConnectionResDto(
    val id: Long,
    val counterpartMemberId: Long,
    val relationType: RelationType,
    val canShareDaily: Boolean,
)

fun ConnectionInvite.toResDto() =
    InviteResDto(
        code = code,
        relationType = relationType,
        status = status,
        expiresAt = expiresAt,
    )
