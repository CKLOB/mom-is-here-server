package com.cklob.momishere.domain.auth

interface MemberService {
    /** 로그인한 회원의 기본 정보와 온보딩 완료 시각을 조회한다. */
    fun getMe(memberId: Long): MemberResDto

    /** 온보딩을 완료 처리한다. 이미 완료한 회원이 다시 호출해도 기존 완료 시각을 유지한다. */
    fun completeOnboarding(memberId: Long): MemberResDto
}
