package com.cklob.momishere.domain.notification

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * FCM 푸시 발송 설정 (docs/adr/0003-push-notification-provider.md, docs/setup/fcm-push.md).
 * credentialsBase64가 비어 있으면 LoggingPushSender로 대체한다.
 */
@ConfigurationProperties("fcm")
data class FcmProperties(
    /** Firebase 서비스 계정 키 JSON을 base64로 인코딩한 값. 비어 있으면 LoggingPushSender를 쓴다. */
    val credentialsBase64: String = "",
    /** 일시 오류(UNAVAILABLE·INTERNAL) 발생 시 최대 재시도 횟수(최초 시도 제외). */
    val maxRetries: Int = 2,
    /** 첫 재시도 전 대기 시간(ms). 재시도마다 2배씩 늘린다. */
    val retryBackoffMillis: Long = 200L,
)
