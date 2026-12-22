package com.cklob.momishere.domain.connect

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.transaction.annotation.Transactional

interface ConnectionRepository : JpaRepository<Connection, Long> {
    // 트랜잭션 밖(NOT_SUPPORTED)에서 불려도 조회가 끝나면 커넥션을 돌려준다. 파생 쿼리에는 기본 트랜잭션이 없다.
    @Transactional(readOnly = true)
    fun findByMemberLowIdAndMemberHighId(
        memberLowId: Long,
        memberHighId: Long,
    ): Connection?

    fun findAllByMemberLowIdOrMemberHighId(
        memberLowId: Long,
        memberHighId: Long,
    ): List<Connection>
}
