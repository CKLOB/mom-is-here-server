package com.cklob.momishere.domain.auth

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "회원")
@RestController
@RequestMapping("/v1/members")
class MemberController(
    private val authService: AuthService,
) {
    @Operation(summary = "회원 탈퇴", description = "회원 데이터와 보유한 refreshToken을 모두 삭제합니다. Apple은 토큰을 철회하고 카카오는 앱 연결을 끊습니다.")
    @DeleteMapping("/me")
    fun withdraw(
        @AuthenticationPrincipal memberId: Long,
    ): ResponseEntity<Void> {
        authService.withdraw(memberId)
        return ResponseEntity.noContent().build()
    }
}
