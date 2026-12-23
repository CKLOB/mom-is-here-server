package com.cklob.momishere.domain.knowhow.family

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface FamilyRecipeIngredientRepository : JpaRepository<FamilyRecipeIngredient, Long> {
    fun findAllByRecipeIdInOrderByIdAsc(recipeIds: Collection<Long>): List<FamilyRecipeIngredient>

    @Modifying
    @Query("DELETE FROM FamilyRecipeIngredient x WHERE x.recipeId = :recipeId")
    fun deleteAllByRecipeId(recipeId: Long)
}
