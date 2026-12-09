package com.cklob.momishere.domain.auth

interface AuthService {
    fun signUp(reqDto: SignUpReqDto): MemberResDto

    fun login(reqDto: LoginReqDto): TokenResDto

    /** 기존 refreshToken은 무효화하고 새 토큰 쌍을 발급한다(회전). */
    fun reissue(reqDto: ReissueReqDto): TokenResDto

    fun logout(memberId: Long)

    /** 회원과 보유한 refreshToken을 모두 지운다. */
    fun withdraw(memberId: Long)
}
