package com.cklob.momishere.domain.notification

import org.slf4j.LoggerFactory

/** iOS PushKit VoIP 푸시 발송기. APNs 자격 증명이 없으면 LoggingVoipPushSender로 대체한다. */
interface VoipPushSender {
    fun sendVoip(
        token: String,
        payload: Map<String, String>,
        expirationEpochSeconds: Long = 0,
    )
}

class LoggingVoipPushSender(
    private val topic: String = ApnsProperties.DEFAULT_VOIP_TOPIC,
) : VoipPushSender {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun sendVoip(
        token: String,
        payload: Map<String, String>,
        expirationEpochSeconds: Long,
    ) {
        log.info(
            "[apns-voip] topic={} token={} expiration={} payload={}",
            topic,
            token,
            expirationEpochSeconds,
            payload,
        )
    }
}
