package com.cklob.momishere.domain.notification

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * APNs VoIP 푸시 발송 설정 (docs/setup/apns-voip.md).
 * keyId·teamId·authKeyBase64 중 하나라도 비어 있으면 LoggingVoipPushSender로 대체한다.
 */
@ConfigurationProperties("apns")
data class ApnsProperties(
    val keyId: String = "",
    val teamId: String = "",
    /** Apple APNs .p8 키 파일을 base64로 인코딩한 문자열. */
    val authKeyBase64: String = "",
    /** PushKit VoIP 토픽(보통 `<bundleId>.voip`). */
    val voipTopic: String = DEFAULT_VOIP_TOPIC,
    /** false면 sandbox(api.sandbox.push.apple.com), true면 운영(api.push.apple.com). */
    val production: Boolean = false,
) {
    fun resolvedVoipTopic(): String = voipTopic.trim().ifEmpty { DEFAULT_VOIP_TOPIC }

    companion object {
        const val DEFAULT_VOIP_TOPIC = "com.cklob.momishere.voip"
    }
}
