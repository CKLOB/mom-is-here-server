package com.cklob.momishere.domain.shopping

import org.springframework.data.jpa.repository.JpaRepository

interface PurchaseRepository : JpaRepository<Purchase, Long> {
    fun findFirstByShoppingItemIdOrderByIdDesc(shoppingItemId: Long): Purchase?

    fun findTop500ByMemberIdOrderByPurchasedAtDescIdDesc(memberId: Long): List<Purchase>

    fun findAllByMemberIdAndCategory(
        memberId: Long,
        category: ItemCategory,
    ): List<Purchase>
}
