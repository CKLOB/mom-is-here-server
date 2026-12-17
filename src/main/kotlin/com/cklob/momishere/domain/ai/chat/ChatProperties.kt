package com.cklob.momishere.domain.ai.chat

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "ai.chat")
data class ChatProperties(
    val retentionDays: Long = 90,
)
