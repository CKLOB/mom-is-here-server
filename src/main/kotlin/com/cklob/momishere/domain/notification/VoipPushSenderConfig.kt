package com.cklob.momishere.domain.notification

import com.cklob.momishere.domain.auth.oauth.parseApplePrivateKey
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

@Configuration
class VoipPushSenderConfig {
    private val log = LoggerFactory.getLogger(javaClass)

    @Bean
    fun voipPushSender(
        properties: ApnsProperties,
        deviceTokenCleaner: DeviceTokenCleaner,
        objectMapper: ObjectMapper,
    ): VoipPushSender {
        val keyId = properties.keyId.trim()
        val teamId = properties.teamId.trim()
        val rawBase64 = properties.authKeyBase64.replace(Regex("\\s+"), "")
        val voipTopic = properties.resolvedVoipTopic()
        val alertTopic = properties.resolvedAlertTopic()

        if (keyId.isEmpty() || teamId.isEmpty() || rawBase64.isEmpty()) {
            log.info(
                "APNs credentials are not fully configured; using LoggingVoipPushSender (voipTopic='{}', alertTopic='{}')",
                voipTopic,
                alertTopic,
            )
            return LoggingVoipPushSender(voipTopic, alertTopic)
        }

        val privateKey = decodeApnsPrivateKey(rawBase64)
        log.info(
            "Initialized ApnsVoipPushSender (voipTopic='{}', alertTopic='{}', production={})",
            voipTopic,
            alertTopic,
            properties.production,
        )
        return ApnsVoipPushSender(
            keyId = keyId,
            teamId = teamId,
            privateKey = privateKey,
            topic = voipTopic,
            production = properties.production,
            deviceTokenCleaner = deviceTokenCleaner,
            objectMapper = objectMapper,
            alertTopic = alertTopic,
        )
    }

    internal fun decodeApnsPrivateKey(rawBase64: String): PrivateKey {
        val decodedBytes =
            try {
                Base64.getDecoder().decode(rawBase64)
            } catch (e: IllegalArgumentException) {
                throw IllegalStateException("APNS_AUTH_KEY_BASE64 is not valid base64", e)
            }
        val decodedText = decodedBytes.toString(Charsets.UTF_8)
        return try {
            if (decodedText.contains("BEGIN PRIVATE KEY")) {
                parseApplePrivateKey(decodedText)
            } else {
                KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(decodedBytes))
            }
        } catch (e: Exception) {
            throw IllegalStateException("APNS_AUTH_KEY_BASE64 is not a valid EC PKCS#8 .p8 private key", e)
        }
    }
}
