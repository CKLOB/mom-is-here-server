package com.cklob.momishere.domain.notification

import org.slf4j.LoggerFactory

/**
 * 실제 FCM 자격 증명이 없는 동안 쓰는 기본 구현. 발송을 로그로만 남긴다.
 * PushSenderConfig가 FCM_CREDENTIALS_BASE64 유무에 따라 FcmPushSender 또는 이 구현을 빈으로 등록한다
 * (docs/adr/0003-push-notification-provider.md).
 */
class LoggingPushSender : PushSender {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun send(
        token: String,
        platform: Platform,
        title: String,
        body: String,
        data: Map<String, String>,
    ) {
        log.info("[push:{}] token={} title={} body={} data={}", platform, token, title, body, data)
    }

    override fun sendData(
        token: String,
        platform: Platform,
        data: Map<String, String>,
        ttlSeconds: Long?,
    ) {
        log.info("[push-data:{}] token={} data={}", platform, token, data)
    }
}
