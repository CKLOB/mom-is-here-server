package com.cklob.momishere.domain.auth

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "회원")
@RestController
@RequestMapping("/v1/members")
class MemberController(
    private val authService: AuthService,
    private val memberService: MemberService,
) {
    @Operation(summary = "내 정보 조회", description = "로그인한 회원의 표시 이름, 기본 정보, 온보딩 완료 시각을 조회합니다.")
    @GetMapping("/me")
    fun getMe(
        @AuthenticationPrincipal memberId: Long,
    ): MemberResDto = memberService.getMe(memberId)

    @Operation(summary = "내 프로필 수정", description = "연결된 가족에게 보이는 표시 이름이나 언어를 바꿉니다.")
    @PatchMapping("/me")
    fun updateMe(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: UpdateMemberReqDto,
    ): MemberResDto = memberService.updateProfile(memberId, reqDto)

    @Operation(
        summary = "온보딩 완료 처리",
        description = "온보딩 완료 시각을 기록합니다. 이미 완료한 회원이 다시 호출해도 기존 완료 시각을 그대로 돌려줍니다.",
    )
    @PostMapping("/me/onboarding/complete")
    fun completeOnboarding(
        @AuthenticationPrincipal memberId: Long,
    ): MemberResDto = memberService.completeOnboarding(memberId)

    @Operation(summary = "회원 탈퇴", description = "회원 데이터와 보유한 refreshToken을 모두 삭제합니다. Apple은 토큰을 철회하고 카카오는 앱 연결을 끊습니다.")
    @DeleteMapping("/me")
    fun withdraw(
        @AuthenticationPrincipal memberId: Long,
    ): ResponseEntity<Void> {
        authService.withdraw(memberId)
        return ResponseEntity.noContent().build()
    }
}
