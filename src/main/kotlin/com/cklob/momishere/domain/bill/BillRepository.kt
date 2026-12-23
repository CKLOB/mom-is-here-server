package com.cklob.momishere.domain.bill

import org.springframework.data.jpa.repository.JpaRepository

interface BillRepository : JpaRepository<Bill, Long> {
    fun findAllByMemberIdOrderByIdAsc(memberId: Long): List<Bill>

    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): Bill?
}
