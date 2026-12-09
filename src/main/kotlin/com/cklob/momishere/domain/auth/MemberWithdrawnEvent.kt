package com.cklob.momishere.domain.auth

/** 회원 행을 지우기 직전에 같은 트랜잭션 안에서 발행한다. DB 밖(외부 공급자)에 남은 회원 데이터를 지우는 쪽이 받는다. */
data class MemberWithdrawnEvent(
    val memberId: Long,
)
