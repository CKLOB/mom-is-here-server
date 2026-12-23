package com.cklob.momishere.domain.connect

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.transaction.annotation.Transactional

interface ConnectionRepository : JpaRepository<Connection, Long> {
    /** 두 사람이 동시에 공유 허용을 바꿔도 서로의 값을 덮어쓰지 않게 줄 세운다(SELECT ... FOR UPDATE). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findLockedById(id: Long): Connection?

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
