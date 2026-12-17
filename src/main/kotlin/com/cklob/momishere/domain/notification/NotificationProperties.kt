package com.cklob.momishere.domain.notification

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "notification")
data class NotificationProperties(
    val historyRetentionDays: Long = 30,
)
