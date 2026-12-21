package com.cklob.momishere.domain.checkincall

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("check-in-call")
data class CheckInCallProperties(
    /** 수신 요청 후 응답이 없으면 MISSED로 전환하는 대기 시간(초). */
    val ringTimeoutSeconds: Long = 60L,
    /** 미응답(MISSED) 전환 스케줄러 주기(ms). */
    val missCheckIntervalMs: Long = 30_000L,
)
