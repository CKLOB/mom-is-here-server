package com.cklob.momishere.domain.shopping

import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

interface PurchaseRepository : JpaRepository<Purchase, Long> {
    fun findFirstByShoppingItemIdOrderByIdDesc(shoppingItemId: Long): Purchase?

    fun findTop500ByMemberIdOrderByPurchasedAtDescIdDesc(memberId: Long): List<Purchase>

    fun findAllByMemberIdAndCategory(
        memberId: Long,
        category: ItemCategory,
    ): List<Purchase>

    fun findAllByMemberIdAndPurchasedAtGreaterThanEqual(
        memberId: Long,
        from: Instant,
    ): List<Purchase>
}
