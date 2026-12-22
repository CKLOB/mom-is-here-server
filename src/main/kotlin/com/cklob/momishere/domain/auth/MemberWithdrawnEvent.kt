package com.cklob.momishere.domain.auth

/** 회원 행을 지우기 직전에 같은 트랜잭션 안에서 발행한다. 회원에 묶인 데이터를 지우는 쪽이 받는다. 커넥션을 잡고 있으므로 여기서 외부를 부르지 않는다. */
data class MemberWithdrawnEvent(
    val memberId: Long,
)
