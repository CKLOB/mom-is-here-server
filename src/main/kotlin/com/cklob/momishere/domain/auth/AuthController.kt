package com.cklob.momishere.domain.auth

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Tag(name = "인증")
@RestController
@RequestMapping("/v1/auth")
class AuthController(
    private val authService: AuthService,
) {
    @Operation(summary = "회원가입")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/sign-up")
    fun signUp(
        @Valid @RequestBody reqDto: SignUpReqDto,
    ): MemberResDto = authService.signUp(reqDto)

    @Operation(summary = "로그인", description = "accessToken과 refreshToken을 돌려줍니다.")
    @PostMapping("/login")
    fun login(
        @Valid @RequestBody reqDto: LoginReqDto,
    ): TokenResDto = authService.login(reqDto)

    @Operation(
        summary = "토큰 재발급",
        description = "refreshToken으로 새 accessToken과 refreshToken을 받습니다. 기존 refreshToken은 이 호출로 무효화됩니다.",
    )
    @PostMapping("/token/reissue")
    fun reissue(
        @Valid @RequestBody reqDto: ReissueReqDto,
    ): TokenResDto = authService.reissue(reqDto)

    @Operation(summary = "로그아웃", description = "보유한 refreshToken을 모두 무효화합니다.")
    @PostMapping("/logout")
    fun logout(
        @AuthenticationPrincipal memberId: Long,
    ): ResponseEntity<Void> {
        authService.logout(memberId)
        return ResponseEntity.noContent().build()
    }
}
