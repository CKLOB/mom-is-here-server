package com.cklob.momishere.domain.auth

/** 탈퇴 트랜잭션을 열기 전에 트랜잭션 없이 발행한다. 탈퇴 전에 꼭 지워야 하는 외부 데이터를 지우는 쪽이 받는다. 받는 쪽이 예외를 던지면 탈퇴하지 않는다. */
data class MemberWithdrawalStartedEvent(
    val memberId: Long,
)
