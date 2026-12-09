package com.cklob.momishere.domain.fridge

import org.springframework.data.jpa.repository.JpaRepository

interface FridgeScanIngredientRepository : JpaRepository<FridgeScanIngredient, Long> {
    fun findAllByScanId(scanId: Long): List<FridgeScanIngredient>

    fun deleteAllByScanId(scanId: Long)
}
