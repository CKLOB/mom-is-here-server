package com.cklob.momishere.domain.knowhow.family

import org.springframework.data.jpa.repository.JpaRepository

interface FamilyRecipeIngredientRepository : JpaRepository<FamilyRecipeIngredient, Long> {
    fun findAllByRecipeIdInOrderByIdAsc(recipeIds: Collection<Long>): List<FamilyRecipeIngredient>
}
