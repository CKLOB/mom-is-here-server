package com.cklob.momishere.global.security

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "jwt")
data class JwtProperties(
    val secret: String,
    val accessTokenExpirationMinutes: Long,
    val refreshTokenExpirationDays: Long,
)
