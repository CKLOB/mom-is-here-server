package com.cklob.momishere.domain.notification

import com.fasterxml.jackson.databind.ObjectMapper
import org.mockito.Mockito.mock
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class VoipPushSenderConfigTest {
    private val deviceTokenCleaner = mock(DeviceTokenCleaner::class.java)
    private val objectMapper = ObjectMapper()
    private val config = VoipPushSenderConfig()

    @Test
    fun `APNs 필수 설정이 비어 있으면 LoggingVoipPushSender를 등록한다`() {
        val sender =
            config.voipPushSender(
                ApnsProperties(keyId = "", teamId = "TEAM123456", authKeyBase64 = "abc"),
                deviceTokenCleaner,
                objectMapper,
            )

        assertIs<LoggingVoipPushSender>(sender)
    }

    @Test
    fun `잘못된 base64 인증 키가 들어오면 기동 시 예외를 던진다`() {
        assertFailsWith<IllegalStateException> {
            config.voipPushSender(
                ApnsProperties(keyId = "KEY1234567", teamId = "TEAM123456", authKeyBase64 = "not-base64!!!"),
                deviceTokenCleaner,
                objectMapper,
            )
        }
    }

    @Test
    fun `유효한 EC p8 키가 주어지면 ApnsVoipPushSender를 등록한다`() {
        val pem = generateTestEcPem()
        val encodedPem = Base64.getEncoder().encodeToString(pem.toByteArray(Charsets.UTF_8))

        val sender =
            config.voipPushSender(
                ApnsProperties(
                    keyId = "KEY1234567",
                    teamId = "TEAM123456",
                    authKeyBase64 = encodedPem,
                    voipTopic = "com.cklob.momishere.voip",
                    production = false,
                ),
                deviceTokenCleaner,
                objectMapper,
            )

        assertIs<ApnsVoipPushSender>(sender)
    }

    @Test
    fun `일반 alert 토픽은 VoIP 토픽에서 voip 접미사를 떼어 유도한다`() {
        assertEquals("com.cklob.momishere", ApnsProperties().resolvedAlertTopic())
        assertEquals("com.example.app", ApnsProperties(voipTopic = "com.example.app.voip").resolvedAlertTopic())
        assertEquals("com.cklob.momishere", ApnsProperties(voipTopic = "   ").resolvedAlertTopic())
    }

    private fun generateTestEcPem(): String {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val pkcs8 = kpg.generateKeyPair().private.encoded
        val body = Base64.getEncoder().encodeToString(pkcs8)
        return "-----BEGIN PRIVATE KEY-----\n$body\n-----END PRIVATE KEY-----"
    }
}
