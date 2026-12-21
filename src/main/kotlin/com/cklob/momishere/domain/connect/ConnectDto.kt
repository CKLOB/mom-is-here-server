package com.cklob.momishere.domain.connect

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotNull
import java.time.Instant

/** relationType은 초대받는 사람이 초대한 사람에게 어떤 관계인지 나타낸다. PARENT면 수락한 사람이 부모가 된다. */
data class CreateInviteReqDto(
    @field:NotNull(message = "relationType은 필수입니다.")
    val relationType: RelationType,
)

data class InviteResDto(
    val code: String,
    val relationType: RelationType,
    val status: InviteStatus,
    val expiresAt: Instant,
    /** 초대 공유용 HTTPS 링크. 도메인(APP_LINK_BASE_URL)이 설정되지 않았으면 null이다. */
    val shareUrl: String? = null,
)

data class UpdateSharePermissionReqDto(
    val canShareDaily: Boolean,
)

data class ConnectionResDto(
    val id: Long,
    val counterpartMemberId: Long,
    val relationType: RelationType,
    val canShareDaily: Boolean,
    /** PARENT 연결에서 부모 쪽 회원. 다른 관계는 null이다. */
    val parentMemberId: Long? = null,
    @Schema(description = "연결된 상대의 표시 이름입니다.")
    val displayName: String? = null,
)

fun ConnectionInvite.toResDto(shareUrl: String? = null) =
    InviteResDto(
        code = code,
        relationType = relationType,
        status = status,
        expiresAt = expiresAt,
        shareUrl = shareUrl,
    )
