package com.cklob.momishere.domain.consent

/** 동의 철회를 커밋한 뒤 트랜잭션 없이 발행한다. 외부(AI 서비스)에 남은 데이터를 지우는 쪽이 받는다. */
data class ConsentRevocationCommittedEvent(
    val memberId: Long,
    val consentType: ConsentType,
)
