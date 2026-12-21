package com.cklob.momishere.domain.notification

import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.AndroidNotification
import com.google.firebase.messaging.ApnsConfig
import com.google.firebase.messaging.Aps
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingException
import com.google.firebase.messaging.Message
import com.google.firebase.messaging.MessagingErrorCode
import com.google.firebase.messaging.Notification
import org.slf4j.LoggerFactory

/**
 * Firebase Cloud Messaging으로 Android·iOS 푸시를 발송한다 (docs/adr/0003-push-notification-provider.md).
 *
 * - UNREGISTERED / INVALID_ARGUMENT 응답은 만료·무효 토큰으로 보고 DB에서 삭제한다.
 * - UNAVAILABLE / INTERNAL 일시 오류는 지수 백오프로 maxRetries회까지 재시도한다.
 * - 최종 실패해도 예외를 전파하지 않아 나머지 기기·회원 발송이 중단되지 않게 한다.
 */
class FcmPushSender(
    private val firebaseMessaging: FirebaseMessaging,
    private val deviceTokenCleaner: DeviceTokenCleaner,
    private val properties: FcmProperties = FcmProperties(),
    private val sleeper: (Long) -> Unit = Thread::sleep,
) : PushSender {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun send(
        token: String,
        platform: Platform,
        title: String,
        body: String,
    ) {
        if (platform == Platform.IOS_VOIP) {
            log.warn("Ignoring IOS_VOIP token in FcmPushSender.send")
            return
        }
        val message = buildMessage(token, platform, title, body)
        sendWithRetry(token, platform, message)
    }

    override fun sendData(
        token: String,
        platform: Platform,
        data: Map<String, String>,
    ) {
        if (platform == Platform.IOS_VOIP) {
            log.warn("Ignoring IOS_VOIP token in FcmPushSender.sendData")
            return
        }
        val message = buildDataMessage(token, platform, data)
        sendWithRetry(token, platform, message)
    }

    private fun sendWithRetry(
        token: String,
        platform: Platform,
        message: Message,
    ) {
        val maxRetries = properties.maxRetries.coerceAtLeast(0)
        val baseBackoffMillis = properties.retryBackoffMillis.coerceAtLeast(0L)

        for (attempt in 0..maxRetries) {
            try {
                firebaseMessaging.send(message)
                return
            } catch (e: FirebaseMessagingException) {
                val errorCode = e.messagingErrorCode
                if (errorCode in INVALID_TOKEN_CODES) {
                    log.info("Removing invalid FCM token: platform={} errorCode={}", platform, errorCode)
                    deleteInvalidToken(token, platform)
                    return
                }
                if (errorCode in RETRYABLE_CODES && attempt < maxRetries) {
                    val delayMillis = baseBackoffMillis shl attempt
                    log.warn(
                        "Transient FCM error (attempt {}/{}), retrying in {}ms: platform={} errorCode={}",
                        attempt + 1,
                        maxRetries + 1,
                        delayMillis,
                        platform,
                        errorCode,
                    )
                    if (!sleepSafely(delayMillis)) return
                    continue
                }
                log.warn(
                    "FCM send failed: platform={} errorCode={} message={}",
                    platform,
                    errorCode,
                    e.message,
                )
                return
            } catch (e: Exception) {
                log.warn("Unexpected error while sending FCM push: platform={}", platform, e)
                return
            }
        }
    }

    internal fun buildMessage(
        token: String,
        platform: Platform,
        title: String,
        body: String,
    ): Message {
        val builder =
            Message
                .builder()
                .setToken(token)
                .setNotification(
                    Notification
                        .builder()
                        .setTitle(title)
                        .setBody(body)
                        .build(),
                )
        when (platform) {
            Platform.IOS ->
                builder.setApnsConfig(
                    ApnsConfig
                        .builder()
                        .setAps(Aps.builder().setSound("default").build())
                        .build(),
                )
            Platform.ANDROID ->
                builder.setAndroidConfig(
                    AndroidConfig
                        .builder()
                        .setPriority(AndroidConfig.Priority.HIGH)
                        .setNotification(
                            AndroidNotification
                                .builder()
                                .setSound("default")
                                .build(),
                        ).build(),
                )
            Platform.IOS_VOIP ->
                throw IllegalArgumentException("IOS_VOIP tokens must be sent via VoipPushSender")
        }
        return builder.build()
    }

    internal fun buildDataMessage(
        token: String,
        platform: Platform,
        data: Map<String, String>,
    ): Message {
        val builder =
            Message
                .builder()
                .setToken(token)
                .putAllData(data)
        if (platform == Platform.ANDROID) {
            builder.setAndroidConfig(
                AndroidConfig
                    .builder()
                    .setPriority(AndroidConfig.Priority.HIGH)
                    .build(),
            )
        }
        return builder.build()
    }

    private fun deleteInvalidToken(
        token: String,
        platform: Platform,
    ) {
        try {
            deviceTokenCleaner.deleteByToken(token)
        } catch (e: Exception) {
            log.warn("Failed to delete invalid device token: platform={}", platform, e)
        }
    }

    private fun sleepSafely(delayMillis: Long): Boolean {
        if (delayMillis <= 0L) return true
        return try {
            sleeper(delayMillis)
            true
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            log.warn("FCM retry sleep interrupted")
            false
        }
    }

    private companion object {
        val INVALID_TOKEN_CODES = setOf(MessagingErrorCode.UNREGISTERED, MessagingErrorCode.INVALID_ARGUMENT)
        val RETRYABLE_CODES = setOf(MessagingErrorCode.UNAVAILABLE, MessagingErrorCode.INTERNAL)
    }
}
