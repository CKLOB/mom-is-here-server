package com.cklob.momishere.domain.connect

import org.springframework.data.jpa.repository.JpaRepository

interface ConnectionRepository : JpaRepository<Connection, Long> {
    fun findByMemberLowIdAndMemberHighId(
        memberLowId: Long,
        memberHighId: Long,
    ): Connection?

    fun findAllByMemberLowIdOrMemberHighId(
        memberLowId: Long,
        memberHighId: Long,
    ): List<Connection>
}
