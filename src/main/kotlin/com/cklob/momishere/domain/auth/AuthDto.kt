package com.cklob.momishere.domain.auth

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

data class SignUpReqDto(
    @field:Email(message = "올바른 이메일 형식이어야 합니다.")
    @field:NotBlank(message = "이메일은 필수입니다.")
    val email: String,
    @field:Size(min = 8, max = 64, message = "비밀번호는 8자 이상 64자 이하여야 합니다.")
    val password: String,
    @field:NotBlank(message = "닉네임은 필수입니다.")
    @field:Size(max = 50, message = "닉네임은 50자 이하여야 합니다.")
    val nickname: String,
)

data class LoginReqDto(
    @field:NotBlank(message = "이메일은 필수입니다.")
    val email: String,
    @field:NotBlank(message = "비밀번호는 필수입니다.")
    val password: String,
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

data class MemberResDto(
    val id: Long,
    val email: String,
    val nickname: String,
)

fun Member.toResDto() =
    MemberResDto(
        id = requireNotNull(id),
        email = email,
        nickname = nickname,
    )
