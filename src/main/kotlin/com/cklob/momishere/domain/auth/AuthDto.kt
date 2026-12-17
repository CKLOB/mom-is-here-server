package com.cklob.momishere.domain.auth

import com.cklob.momishere.domain.auth.oauth.OAuthProvider
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.Instant

data class OAuthLoginReqDto(
    @Schema(description = "로그인한 공급자입니다.")
    val provider: OAuthProvider,
    @Schema(description = "공급자 SDK가 돌려준 ID 토큰(OIDC)입니다. 카카오는 OpenID Connect를 켜야 받습니다.")
    @field:NotBlank(message = "idToken은 필수입니다.")
    val idToken: String,
    @Schema(
        description =
            "선택. 앱이 만든 원문 nonce입니다. 앱은 이 값을 SHA-256 hex로 바꿔 공급자에 넘깁니다. " +
                "보내면 ID 토큰의 nonce가 그 해시와 같아야 합니다.",
    )
    @field:Size(max = 200, message = "nonce는 200자 이하여야 합니다.")
    val nonce: String? = null,
    @Schema(description = "선택. 처음 가입할 때 쓸 이름입니다. 없으면 공급자가 준 이름, 그것도 없으면 '회원'입니다. 이미 가입한 회원은 바꾸지 않습니다.")
    @field:Size(max = 50, message = "닉네임은 50자 이하여야 합니다.")
    val nickname: String? = null,
    @Schema(description = "Apple 로그인일 때만. Apple이 함께 준 authorizationCode입니다. 탈퇴할 때 Apple 연결을 철회하는 데 씁니다.")
    @field:Size(max = 1000, message = "authorizationCode는 1000자 이하여야 합니다.")
    val authorizationCode: String? = null,
)

data class ReissueReqDto(
    @field:NotBlank(message = "refreshToken은 필수입니다.")
    val refreshToken: String,
)

data class TokenResDto(
    @Schema(description = "API 호출에 쓰는 단명 토큰입니다.")
    val accessToken: String,
    @Schema(description = "accessToken 재발급에 쓰는 토큰입니다. 재발급마다 바뀝니다.")
    val refreshToken: String,
)

data class OAuthLoginResDto(
    @Schema(description = "API 호출에 쓰는 단명 토큰입니다.")
    val accessToken: String,
    @Schema(description = "accessToken 재발급에 쓰는 토큰입니다. 재발급마다 바뀝니다.")
    val refreshToken: String,
    @Schema(description = "이번 로그인으로 회원이 새로 만들어졌는지입니다. true면 앱은 약관 동의와 온보딩으로 보냅니다.")
    val newMember: Boolean,
    @Schema(description = "온보딩 완료 시각입니다. null이면 아직 온보딩을 마치지 않은 상태입니다.")
    val onboardingCompletedAt: Instant?,
)
