package com.cklob.momishere.domain.consent

/** 동의를 철회했을 때 같은 트랜잭션 안에서 발행한다. 동의에 묶인 데이터를 지우는 쪽이 받는다. */
data class ConsentRevokedEvent(
    val memberId: Long,
    val consentType: ConsentType,
)
