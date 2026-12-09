package com.cklob.momishere.domain.shopping

import org.springframework.data.jpa.repository.JpaRepository

interface ShoppingItemRepository : JpaRepository<ShoppingItem, Long> {
    fun findAllByMemberId(memberId: Long): List<ShoppingItem>

    fun findAllByMemberIdAndCheckedFalse(memberId: Long): List<ShoppingItem>
}
