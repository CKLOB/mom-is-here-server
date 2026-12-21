package com.cklob.momishere.domain.notification

import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional

/**
 * 만료·무효 디바이스 토큰을 독립 쓰기 트랜잭션으로 삭제한다.
 * sendNotice처럼 readOnly 트랜잭션 안에서 호출되더라도 삭제가 정상 반영되게 한다.
 */
@Component
class DeviceTokenCleaner(
    private val deviceTokenRepository: DeviceTokenRepository,
) {
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun deleteByToken(token: String) {
        deviceTokenRepository.deleteByToken(token)
    }
}
