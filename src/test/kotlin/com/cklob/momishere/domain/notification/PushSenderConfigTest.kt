package com.cklob.momishere.domain.notification

import org.mockito.Mockito.mock
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class PushSenderConfigTest {
    private val deviceTokenCleaner = mock(DeviceTokenCleaner::class.java)

    @Test
    fun `서비스 계정 키가 비어 있으면 LoggingPushSender를 등록한다`() {
        val config = PushSenderConfig()

        val sender = config.pushSender(FcmProperties(credentialsBase64 = ""), deviceTokenCleaner)

        assertIs<LoggingPushSender>(sender)
    }

    @Test
    fun `서비스 계정 키가 공백뿐이어도 LoggingPushSender를 등록한다`() {
        val config = PushSenderConfig()

        val sender = config.pushSender(FcmProperties(credentialsBase64 = "   "), deviceTokenCleaner)

        assertIs<LoggingPushSender>(sender)
    }

    @Test
    fun `잘못된 base64 서비스 계정 키가 들어오면 기동 시 예외를 던진다`() {
        val config = PushSenderConfig()

        assertFailsWith<IllegalStateException> {
            config.pushSender(FcmProperties(credentialsBase64 = "not-valid-base64!!!"), deviceTokenCleaner)
        }
    }

    @Test
    fun `base64는 맞지만 서비스 계정 JSON이 아니면 기동 시 예외를 던진다`() {
        val config = PushSenderConfig()
        val encoded = Base64.getEncoder().encodeToString("not-json".toByteArray())

        assertFailsWith<IllegalStateException> {
            config.pushSender(FcmProperties(credentialsBase64 = encoded), deviceTokenCleaner)
        }
    }
}
