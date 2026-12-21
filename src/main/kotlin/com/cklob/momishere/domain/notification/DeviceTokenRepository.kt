package com.cklob.momishere.domain.notification

import org.springframework.data.jpa.repository.JpaRepository

interface DeviceTokenRepository : JpaRepository<DeviceToken, Long> {
    fun findAllByMemberId(memberId: Long): List<DeviceToken>

    fun findAllByMemberIdAndPlatformIn(
        memberId: Long,
        platforms: Collection<Platform>,
    ): List<DeviceToken>

    fun findByToken(token: String): DeviceToken?

    fun deleteByToken(token: String)
}
