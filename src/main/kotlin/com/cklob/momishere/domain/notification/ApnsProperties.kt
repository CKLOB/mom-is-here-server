package com.cklob.momishere.domain.notification

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * APNs 푸시 발송 설정 (iOS VoIP·일반 alert 공용, docs/setup/apns-voip.md).
 * keyId·teamId·authKeyBase64 중 하나라도 비어 있으면 LoggingVoipPushSender로 대체한다.
 */
@ConfigurationProperties("apns")
data class ApnsProperties(
    val keyId: String = "",
    val teamId: String = "",
    /** Apple APNs .p8 키 파일을 base64로 인코딩한 문자열. */
    val authKeyBase64: String = "",
    /** PushKit VoIP 토픽(보통 `<bundleId>.voip`). 일반 alert 토픽은 `.voip` 접미사를 떼어 유도한다. */
    val voipTopic: String = DEFAULT_VOIP_TOPIC,
    /** 먼저 보낼 환경. false면 sandbox(api.sandbox.push.apple.com), true면 운영(api.push.apple.com). */
    val production: Boolean = false,
) {
    fun resolvedVoipTopic(): String = voipTopic.trim().ifEmpty { DEFAULT_VOIP_TOPIC }

    fun resolvedAlertTopic(): String = resolvedVoipTopic().removeSuffix(VOIP_TOPIC_SUFFIX).ifEmpty { DEFAULT_ALERT_TOPIC }

    companion object {
        const val DEFAULT_ALERT_TOPIC = "com.cklob.momishere"
        const val VOIP_TOPIC_SUFFIX = ".voip"
        const val DEFAULT_VOIP_TOPIC = "$DEFAULT_ALERT_TOPIC$VOIP_TOPIC_SUFFIX"
    }
}
