package com.cklob.momishere.domain.notification

import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingException
import com.google.firebase.messaging.Message
import com.google.firebase.messaging.MessagingErrorCode
import org.mockito.ArgumentMatchers.any
import org.mockito.BDDMockito.given
import org.mockito.BDDMockito.willThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class FcmPushSenderTest {
    private val firebaseMessaging = mock(FirebaseMessaging::class.java)
    private val deviceTokenCleaner = mock(DeviceTokenCleaner::class.java)
    private val sleptMillis = mutableListOf<Long>()

    private fun sender(
        maxRetries: Int = 2,
        backoffMillis: Long = 100L,
    ) = FcmPushSender(
        firebaseMessaging = firebaseMessaging,
        deviceTokenCleaner = deviceTokenCleaner,
        properties = FcmProperties(maxRetries = maxRetries, retryBackoffMillis = backoffMillis),
        sleeper = { sleptMillis.add(it) },
    )

    private fun fcmException(code: MessagingErrorCode?): FirebaseMessagingException {
        val ex = mock(FirebaseMessagingException::class.java)
        given(ex.messagingErrorCode).willReturn(code)
        given(ex.message).willReturn("fcm error: $code")
        return ex
    }

    @Test
    fun `Android 푸시를 정상 발송한다`() {
        given(firebaseMessaging.send(any(Message::class.java))).willReturn("projects/p/messages/1")

        sender().send("android-token", Platform.ANDROID, "엄빠", "빨래 할 시간이야")

        verify(firebaseMessaging, times(1)).send(any(Message::class.java))
        verifyNoInteractions(deviceTokenCleaner)
    }

    @Test
    fun `Android 푸시에 알림과 함께 data를 넣는다`() {
        val data = mapOf("notificationId" to "42", "deepLink" to "/routines")

        val message = sender().buildMessage("android-token", Platform.ANDROID, "엄빠", "안녕", data)

        assertEquals(data, message.field("data"))
        assertNotNull(message.field("notification"))
    }

    @Test
    fun `UNREGISTERED 오류 시 디바이스 토큰을 삭제하고 재시도하지 않는다`() {
        val ex = fcmException(MessagingErrorCode.UNREGISTERED)
        given(firebaseMessaging.send(any(Message::class.java))).willThrow(ex)

        sender().send("expired-token", Platform.ANDROID, "엄빠", "안녕")

        verify(firebaseMessaging, times(1)).send(any(Message::class.java))
        verify(deviceTokenCleaner, times(1)).deleteByToken("expired-token")
        assertEquals(emptyList(), sleptMillis)
    }

    @Test
    fun `INVALID_ARGUMENT 오류 시 디바이스 토큰을 삭제하고 재시도하지 않는다`() {
        val ex = fcmException(MessagingErrorCode.INVALID_ARGUMENT)
        given(firebaseMessaging.send(any(Message::class.java))).willThrow(ex)

        sender().send("bad-token", Platform.ANDROID, "엄빠", "안녕")

        verify(firebaseMessaging, times(1)).send(any(Message::class.java))
        verify(deviceTokenCleaner, times(1)).deleteByToken("bad-token")
        assertEquals(emptyList(), sleptMillis)
    }

    @Test
    fun `UNAVAILABLE 일시 오류는 지수 백오프로 재시도해 성공한다`() {
        val unavailable = fcmException(MessagingErrorCode.UNAVAILABLE)
        val internal = fcmException(MessagingErrorCode.INTERNAL)
        given(firebaseMessaging.send(any(Message::class.java)))
            .willThrow(unavailable)
            .willThrow(internal)
            .willReturn("projects/p/messages/ok")

        sender(maxRetries = 2, backoffMillis = 100L).send("t", Platform.ANDROID, "엄빠", "안녕")

        verify(firebaseMessaging, times(3)).send(any(Message::class.java))
        verifyNoInteractions(deviceTokenCleaner)
        assertEquals(listOf(100L, 200L), sleptMillis)
    }

    @Test
    fun `일시 오류가 재시도 한도를 넘어도 예외를 전파하지 않고 토큰을 유지한다`() {
        val unavailable = fcmException(MessagingErrorCode.UNAVAILABLE)
        given(firebaseMessaging.send(any(Message::class.java))).willThrow(unavailable)

        sender(maxRetries = 2, backoffMillis = 50L).send("t", Platform.ANDROID, "엄빠", "안녕")

        verify(firebaseMessaging, times(3)).send(any(Message::class.java))
        verifyNoInteractions(deviceTokenCleaner)
        assertEquals(listOf(50L, 100L), sleptMillis)
    }

    @Test
    fun `설정 불일치 오류는 재시도하거나 토큰을 삭제하지 않는다`() {
        val ex = fcmException(MessagingErrorCode.SENDER_ID_MISMATCH)
        given(firebaseMessaging.send(any(Message::class.java))).willThrow(ex)

        sender().send("t", Platform.ANDROID, "엄빠", "안녕")

        verify(firebaseMessaging, times(1)).send(any(Message::class.java))
        verifyNoInteractions(deviceTokenCleaner)
        assertEquals(emptyList(), sleptMillis)
    }

    @Test
    fun `토큰 삭제 중 DB 오류가 나도 예외를 전파하지 않는다`() {
        val ex = fcmException(MessagingErrorCode.UNREGISTERED)
        given(firebaseMessaging.send(any(Message::class.java))).willThrow(ex)
        willThrow(RuntimeException("db down")).given(deviceTokenCleaner).deleteByToken("expired-token")

        sender().send("expired-token", Platform.ANDROID, "엄빠", "안녕")

        verify(deviceTokenCleaner, times(1)).deleteByToken("expired-token")
    }

    @Test
    fun `Android 안부 전화용 high priority data-only 메시지를 발송한다`() {
        given(firebaseMessaging.send(any(Message::class.java))).willReturn("projects/p/messages/data-1")

        sender().sendData(
            token = "android-token",
            platform = Platform.ANDROID,
            data = mapOf("type" to "CHECK_IN_CALL", "checkInCallId" to "42", "callerName" to "엄마"),
        )

        verify(firebaseMessaging, times(1)).send(any(Message::class.java))
        verifyNoInteractions(deviceTokenCleaner)
    }

    @Test
    fun `IOS와 IOS_VOIP 토큰은 FcmPushSender에서 발송하지 않고 무시한다`() {
        val pushSender = sender()

        pushSender.send("ios-token", Platform.IOS, "엄빠", "안녕")
        pushSender.sendData("ios-token", Platform.IOS, mapOf("type" to "CHECK_IN_CALL"))
        pushSender.send("voip-token", Platform.IOS_VOIP, "엄빠", "안녕")
        pushSender.sendData("voip-token", Platform.IOS_VOIP, mapOf("type" to "CHECK_IN_CALL"))

        verifyNoInteractions(firebaseMessaging)
        verifyNoInteractions(deviceTokenCleaner)
    }

    // Message는 내용을 읽는 공개 메서드가 없다.
    private fun Message.field(name: String): Any? =
        Message::class.java
            .getDeclaredField(name)
            .apply { isAccessible = true }
            .get(this)
}
