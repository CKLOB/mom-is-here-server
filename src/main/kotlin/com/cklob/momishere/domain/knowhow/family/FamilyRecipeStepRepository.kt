package com.cklob.momishere.domain.knowhow.family

import org.springframework.data.jpa.repository.JpaRepository

interface FamilyRecipeStepRepository : JpaRepository<FamilyRecipeStep, Long> {
    fun findAllByRecipeIdInOrderByStepOrderAsc(recipeIds: Collection<Long>): List<FamilyRecipeStep>
}
