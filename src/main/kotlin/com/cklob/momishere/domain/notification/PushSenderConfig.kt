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
    ): PushSender {
        val rawBase64 = properties.credentialsBase64.replace(Regex("\\s+"), "")
        if (rawBase64.isEmpty()) {
            log.info("FCM_CREDENTIALS_BASE64 is not set; using LoggingPushSender")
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
        val options = FirebaseOptions.builder().setCredentials(credentials).build()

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
    }
}
