package com.cklob.momishere.domain.auth

import com.cklob.momishere.domain.auth.oauth.OAuthProvider

interface AuthService {
    /** 공급자 ID 토큰으로 로그인한다. 처음 보는 공급자 계정이면 회원을 만든다. */
    fun loginWithOAuth(reqDto: OAuthLoginReqDto): OAuthLoginResDto

    /** 기존 refreshToken은 무효화하고 새 토큰 쌍을 발급한다(회전). */
    fun reissue(reqDto: ReissueReqDto): TokenResDto

    fun logout(memberId: Long)

    /** 회원과 보유한 refreshToken·공급자 계정을 모두 지운다. 공급자 연결은 커밋 뒤에 끊는다. */
    fun withdraw(memberId: Long)

    /**
     * 민감한 작업 전 본인 확인. 이 회원이 쓰는 공급자로 방금 다시 로그인해 받은 ID 토큰이어야 한다.
     * 다른 사람의 계정이거나 오래된 토큰이면 401이다.
     */
    fun verifyReauthentication(
        memberId: Long,
        provider: OAuthProvider,
        idToken: String,
    )
}
