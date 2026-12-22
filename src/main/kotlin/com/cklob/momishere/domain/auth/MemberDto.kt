package com.cklob.momishere.domain.auth

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Size
import java.time.Instant

data class MemberResDto(
    @Schema(description = "회원 ID입니다.")
    val id: Long,
    @Schema(description = "공급자가 알려 준 이메일입니다. 없을 수 있습니다.")
    val email: String?,
    @Schema(description = "표시 이름(닉네임)입니다.")
    val nickname: String,
    @Schema(description = "연결된 가족에게 표시되는 이름입니다. 가입 시 소셜 계정 이름으로 채워지고 언제든 바꿀 수 있습니다.")
    val displayName: String,
    @Schema(description = "회원 언어입니다. 기본값은 KO입니다.")
    val language: MemberLanguage,
    @Schema(description = "가입 시각입니다.")
    val createdAt: Instant,
    @Schema(description = "온보딩 완료 시각입니다. null이면 아직 온보딩을 마치지 않은 상태입니다.")
    val onboardingCompletedAt: Instant?,
)

data class UpdateMemberReqDto(
    @Schema(description = "연결된 가족에게 표시할 이름입니다. 생략하면 유지하며, 보내면 앞뒤 공백을 제외한 1~50자여야 합니다.")
    @field:Size(max = 50, message = "표시 이름은 50자 이하여야 합니다.")
    val displayName: String? = null,
    @Schema(description = "회원 언어입니다. 생략하면 유지합니다.")
    val language: MemberLanguage? = null,
)

fun Member.toResDto(): MemberResDto =
    MemberResDto(
        id = requireNotNull(id),
        email = email,
        nickname = nickname,
        displayName = nickname,
        language = language,
        createdAt = createdAt,
        onboardingCompletedAt = onboardingCompletedAt,
    )
