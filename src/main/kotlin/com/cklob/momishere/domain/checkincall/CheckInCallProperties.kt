package com.cklob.momishere.domain.checkincall

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("check-in-call")
data class CheckInCallProperties(
    /** 수신 요청 후 응답이 없으면 MISSED로 전환하는 대기 시간(초). */
    val ringTimeoutSeconds: Long = 60L,
    /** 미응답(MISSED) 전환 스케줄러 주기(ms). */
    val missCheckIntervalMs: Long = 30_000L,
    /** MISSED가 된 뒤에도 수락을 허용하는 시간(초). */
    val lateAcceptSeconds: Long = 300L,
    /** 테스트 발신을 쓸 수 있는 회원 ID. 비어 있으면 아무도 쓸 수 없다. */
    val testMemberIds: Set<Long> = emptySet(),
)
