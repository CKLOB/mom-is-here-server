package com.cklob.momishere.domain.fridge

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

/** AI가 추정했거나 사용자가 확인·수정한 재료 후보 하나. */
@Entity
@Table(name = "fridge_scan_ingredient")
class FridgeScanIngredient(
    @Column(nullable = false)
    val scanId: Long,
    @Column(nullable = false, length = 50)
    val name: String,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
