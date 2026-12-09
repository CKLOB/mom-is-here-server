package com.cklob.momishere.domain.notification

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * 실제 FCM 자격 증명이 없는 동안 쓰는 기본 구현. 발송을 로그로만 남긴다.
 * 자격 증명이 준비되면 PushSender 구현을 추가하고 이 빈을 대체한다 (docs/adr/0003-push-notification-provider.md).
 */
@Component
class LoggingPushSender : PushSender {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun send(
        token: String,
        platform: Platform,
        title: String,
        body: String,
    ) {
        log.info("[push:{}] token={} title={} body={}", platform, token, title, body)
    }
}
