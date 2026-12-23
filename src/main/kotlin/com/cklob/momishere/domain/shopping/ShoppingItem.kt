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

@Entity
@Table(name = "shopping_item")
class ShoppingItem(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false, length = 100)
    var name: String,
    @Column(length = 50)
    var quantity: String? = null,
    @Column(nullable = false)
    var checked: Boolean = false,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    val source: ItemSource = ItemSource.MANUAL,
    @Column(length = 100)
    val sourceName: String? = null,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    /** 사용자가 정한 분류. null이면 [resolvedCategory]가 짐작한다. */
    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    var category: ItemCategory? = null,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
