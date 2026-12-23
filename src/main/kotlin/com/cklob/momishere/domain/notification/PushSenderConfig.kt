package com.cklob.momishere.domain.notification

import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.Base64

@Configuration
class PushSenderConfig {
    private val log = LoggerFactory.getLogger(javaClass)
    private var firebaseApp: FirebaseApp? = null

    @Bean
    fun pushSender(
        properties: FcmProperties,
        deviceTokenCleaner: DeviceTokenCleaner,
        voipPushSender: VoipPushSender,
    ): PushSender {
        val fcmDelegate = createFcmDelegate(properties, deviceTokenCleaner)
        return PlatformRoutingPushSender(fcmDelegate, voipPushSender)
    }

    private fun createFcmDelegate(
        properties: FcmProperties,
        deviceTokenCleaner: DeviceTokenCleaner,
    ): PushSender {
        val rawBase64 = properties.credentialsBase64.replace(Regex("\\s+"), "")
        if (rawBase64.isEmpty()) {
            log.info("FCM_CREDENTIALS_BASE64 is not set; using LoggingPushSender for Android")
            return LoggingPushSender()
        }

        val credentialsBytes =
            try {
                Base64.getDecoder().decode(rawBase64)
            } catch (e: IllegalArgumentException) {
                throw IllegalStateException("FCM_CREDENTIALS_BASE64 is not valid base64", e)
            }

        val credentials =
            try {
                GoogleCredentials.fromStream(ByteArrayInputStream(credentialsBytes))
            } catch (e: IOException) {
                throw IllegalStateException("FCM_CREDENTIALS_BASE64 is not a valid Firebase service account JSON", e)
            }
        // 지정하지 않으면 0(무한 대기)이다. 응답이 없으면 스케줄러 스레드가 계속 묶인다.
        val options =
            FirebaseOptions
                .builder()
                .setCredentials(credentials)
                .setConnectTimeout(CONNECT_TIMEOUT_MILLIS)
                .setReadTimeout(READ_TIMEOUT_MILLIS)
                .build()

        FirebaseApp.getApps().firstOrNull { it.name == FIREBASE_APP_NAME }?.delete()
        val app = FirebaseApp.initializeApp(options, FIREBASE_APP_NAME)
        firebaseApp = app
        log.info("Initialized FcmPushSender with FirebaseApp '{}'", FIREBASE_APP_NAME)
        return FcmPushSender(FirebaseMessaging.getInstance(app), deviceTokenCleaner, properties)
    }

    @PreDestroy
    fun destroy() {
        firebaseApp?.let {
            it.delete()
            firebaseApp = null
        }
    }

    private companion object {
        const val FIREBASE_APP_NAME = "mom-is-here-fcm"

        // APNs(ApnsVoipPushSender)와 같은 값이다.
        const val CONNECT_TIMEOUT_MILLIS = 5_000
        const val READ_TIMEOUT_MILLIS = 10_000
    }
}

/**
 * 플랫폼별로 푸시 발송기를 분기한다.
 * - ANDROID -> FCM (미설정 시 LoggingPushSender)
 * - IOS -> APNs alert (미설정 시 LoggingVoipPushSender)
 * - IOS_VOIP -> APNs voip (미설정 시 LoggingVoipPushSender)
 */
class PlatformRoutingPushSender(
    internal val fcmPushSender: PushSender,
    internal val apnsPushSender: VoipPushSender,
) : PushSender {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun send(
        token: String,
        platform: Platform,
        title: String,
        body: String,
        data: Map<String, String>,
    ) {
        when (platform) {
            Platform.ANDROID -> fcmPushSender.send(token, platform, title, body, data)
            Platform.IOS -> apnsPushSender.sendAlert(token, title, body, data)
            Platform.IOS_VOIP -> log.warn("Ignoring IOS_VOIP token in PushSender.send")
        }
    }

    override fun sendData(
        token: String,
        platform: Platform,
        data: Map<String, String>,
        ttlSeconds: Long?,
    ) {
        when (platform) {
            Platform.ANDROID -> fcmPushSender.sendData(token, platform, data, ttlSeconds)
            Platform.IOS -> log.warn("Ignoring IOS token in PushSender.sendData")
            Platform.IOS_VOIP -> apnsPushSender.sendVoip(token, data)
        }
    }
}
