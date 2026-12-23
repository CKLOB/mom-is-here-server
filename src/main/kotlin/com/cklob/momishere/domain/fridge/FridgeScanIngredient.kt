package com.cklob.momishere.domain.fridge

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.math.BigDecimal

/** AI가 추정했거나 사용자가 확인·수정한 재료 후보 하나. */
@Entity
@Table(name = "fridge_scan_ingredient")
class FridgeScanIngredient(
    @Column(nullable = false)
    val scanId: Long,
    @Column(nullable = false, length = 100)
    val name: String,
    @Column
    val quantity: BigDecimal? = null,
    @Column(length = 20)
    val unit: String? = null,
    /** AI가 확실하지 않다고 본 후보. 사용자가 확인하면 false다. */
    @Column(nullable = false)
    val uncertain: Boolean = false,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
