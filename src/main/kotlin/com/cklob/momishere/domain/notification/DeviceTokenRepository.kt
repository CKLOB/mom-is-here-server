package com.cklob.momishere.domain.notification

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.transaction.annotation.Transactional

interface DeviceTokenRepository : JpaRepository<DeviceToken, Long> {
    fun findAllByMemberId(memberId: Long): List<DeviceToken>

    // 트랜잭션 밖(NOT_SUPPORTED)에서 불려도 조회가 끝나면 커넥션을 돌려준다. 파생 쿼리에는 기본 트랜잭션이 없다.
    @Transactional(readOnly = true)
    fun findAllByMemberIdAndPlatformIn(
        memberId: Long,
        platforms: Collection<Platform>,
    ): List<DeviceToken>

    @Query("SELECT DISTINCT d.memberId FROM DeviceToken d WHERE d.platform IN :platforms")
    fun findMemberIdsByPlatformIn(platforms: Collection<Platform>): List<Long>

    fun findByToken(token: String): DeviceToken?

    fun deleteByToken(token: String)
}
