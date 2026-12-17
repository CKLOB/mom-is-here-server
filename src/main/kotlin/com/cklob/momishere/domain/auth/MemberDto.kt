package com.cklob.momishere.domain.auth

import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

data class MemberResDto(
    @Schema(description = "회원 ID입니다.")
    val id: Long,
    @Schema(description = "공급자가 알려 준 이메일입니다. 없을 수 있습니다.")
    val email: String?,
    @Schema(description = "표시 이름(닉네임)입니다.")
    val nickname: String,
    @Schema(description = "가입 시각입니다.")
    val createdAt: Instant,
    @Schema(description = "온보딩 완료 시각입니다. null이면 아직 온보딩을 마치지 않은 상태입니다.")
    val onboardingCompletedAt: Instant?,
)

fun Member.toResDto(): MemberResDto =
    MemberResDto(
        id = requireNotNull(id),
        email = email,
        nickname = nickname,
        createdAt = createdAt,
        onboardingCompletedAt = onboardingCompletedAt,
    )
