package com.cklob.momishere.domain.shopping

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.time.LocalDate

/** 장보기 항목을 샀다고 표시한 기록. 항목을 지워도 남는다. */
@Entity
@Table(name = "purchase")
class Purchase(
    @Column(nullable = false)
    val memberId: Long,
    @Column
    val shoppingItemId: Long?,
    /** 이 구매로 새로 생긴 재료. 이미 있던 재료면 null이다. */
    @Column
    val ownedItemId: Long?,
    @Column(nullable = false, length = 100)
    val name: String,
    @Column(length = 50)
    val quantity: String?,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    val category: ItemCategory,
    @Column(nullable = false)
    val purchasedAt: Instant,
    /** 이 구매를 근거로 한 다시 살 때 제안에 답한 날. 답하지 않았으면 null이다. */
    @Column
    var repurchaseAnsweredOn: LocalDate? = null,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
