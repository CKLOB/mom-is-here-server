package com.cklob.momishere.domain.notification

import org.slf4j.LoggerFactory

/** iOS APNs 푸시 발송기(PushKit VoIP·일반 alert). APNs 자격 증명이 없으면 LoggingVoipPushSender로 대체한다. */
interface VoipPushSender {
    fun sendVoip(
        token: String,
        payload: Map<String, String>,
        expirationEpochSeconds: Long = 0,
    )

    fun sendAlert(
        token: String,
        title: String,
        body: String,
        data: Map<String, String> = emptyMap(),
    )
}

class LoggingVoipPushSender(
    private val topic: String = ApnsProperties.DEFAULT_VOIP_TOPIC,
    private val alertTopic: String = ApnsProperties.DEFAULT_ALERT_TOPIC,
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

    override fun sendAlert(
        token: String,
        title: String,
        body: String,
        data: Map<String, String>,
    ) {
        log.info(
            "[apns-alert] topic={} token={} title={} body={} data={}",
            alertTopic,
            token,
            title,
            body,
            data,
        )
    }
}
