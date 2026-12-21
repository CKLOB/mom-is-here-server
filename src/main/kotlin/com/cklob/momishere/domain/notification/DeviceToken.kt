package com.cklob.momishere.domain.notification

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "device_token")
class DeviceToken(
    @Column(nullable = false)
    var memberId: Long,
    @Column(nullable = false, unique = true, length = 512)
    val token: String,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    var platform: Platform,
    @Column(nullable = false)
    var registeredAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
