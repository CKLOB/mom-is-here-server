package com.cklob.momishere.domain.shopping

import org.springframework.data.jpa.repository.JpaRepository

interface OwnedItemRepository : JpaRepository<OwnedItem, Long> {
    fun findAllByMemberId(memberId: Long): List<OwnedItem>
}
