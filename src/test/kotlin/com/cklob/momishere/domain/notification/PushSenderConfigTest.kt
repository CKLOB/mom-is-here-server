package com.cklob.momishere.domain.notification

import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class PushSenderConfigTest {
    private val deviceTokenCleaner = mock(DeviceTokenCleaner::class.java)
    private val voipPushSender = mock(VoipPushSender::class.java)

    @Test
    fun `서비스 계정 키가 비어 있으면 Android 위임자로 LoggingPushSender를 등록한다`() {
        val config = PushSenderConfig()

        val sender = config.pushSender(FcmProperties(credentialsBase64 = ""), deviceTokenCleaner, voipPushSender)

        val routing = assertIs<PlatformRoutingPushSender>(sender)
        assertIs<LoggingPushSender>(routing.fcmPushSender)
    }

    @Test
    fun `서비스 계정 키가 공백뿐이어도 Android 위임자로 LoggingPushSender를 등록한다`() {
        val config = PushSenderConfig()

        val sender = config.pushSender(FcmProperties(credentialsBase64 = "   "), deviceTokenCleaner, voipPushSender)

        val routing = assertIs<PlatformRoutingPushSender>(sender)
        assertIs<LoggingPushSender>(routing.fcmPushSender)
    }

    @Test
    fun `잘못된 base64 서비스 계정 키가 들어오면 기동 시 예외를 던진다`() {
        val config = PushSenderConfig()

        assertFailsWith<IllegalStateException> {
            config.pushSender(FcmProperties(credentialsBase64 = "not-valid-base64!!!"), deviceTokenCleaner, voipPushSender)
        }
    }

    @Test
    fun `base64는 맞지만 서비스 계정 JSON이 아니면 기동 시 예외를 던진다`() {
        val config = PushSenderConfig()
        val encoded = Base64.getEncoder().encodeToString("not-json".toByteArray())

        assertFailsWith<IllegalStateException> {
            config.pushSender(FcmProperties(credentialsBase64 = encoded), deviceTokenCleaner, voipPushSender)
        }
    }

    @Test
    fun `플랫폼별로 ANDROID는 FCM으로 IOS는 APNs alert로 IOS_VOIP는 APNs voip로 라우팅한다`() {
        val fcmDelegate = mock(PushSender::class.java)
        val apnsDelegate = mock(VoipPushSender::class.java)
        val router = PlatformRoutingPushSender(fcmDelegate, apnsDelegate)

        val data = mapOf("notificationId" to "42")
        router.send("android-tok", Platform.ANDROID, "엄빠", "안드로이드 알림", data)
        router.sendData("android-tok", Platform.ANDROID, mapOf("type" to "CHECK_IN_CALL"))
        router.send("ios-tok", Platform.IOS, "엄빠", "iOS 알림", data)
        router.sendData("voip-tok", Platform.IOS_VOIP, mapOf("type" to "CHECK_IN_CALL"))

        verify(fcmDelegate).send("android-tok", Platform.ANDROID, "엄빠", "안드로이드 알림", data)
        verify(fcmDelegate).sendData("android-tok", Platform.ANDROID, mapOf("type" to "CHECK_IN_CALL"))
        verify(apnsDelegate).sendAlert("ios-tok", "엄빠", "iOS 알림", data)
        verify(apnsDelegate).sendVoip("voip-tok", mapOf("type" to "CHECK_IN_CALL"))
    }

    @Test
    fun `라우터가 지원하지 않는 플랫폼-메서드 조합은 발송하지 않고 무시한다`() {
        val fcmDelegate = mock(PushSender::class.java)
        val apnsDelegate = mock(VoipPushSender::class.java)
        val router = PlatformRoutingPushSender(fcmDelegate, apnsDelegate)

        router.send("voip-tok", Platform.IOS_VOIP, "엄빠", "무시")
        router.sendData("ios-tok", Platform.IOS, mapOf("k" to "v"))

        verifyNoInteractions(fcmDelegate)
        verifyNoInteractions(apnsDelegate)
    }
}
