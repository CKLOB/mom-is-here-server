package com.cklob.momishere.domain.knowhow.family

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface FamilyRecipeStepRepository : JpaRepository<FamilyRecipeStep, Long> {
    fun findAllByRecipeIdInOrderByStepOrderAsc(recipeIds: Collection<Long>): List<FamilyRecipeStep>

    /** 엔티티 삭제는 새 단계 저장보다 늦게 나가 uq_family_recipe_step_order에 걸린다. 바로 지운다. */
    @Modifying
    @Query("DELETE FROM FamilyRecipeStep x WHERE x.recipeId = :recipeId")
    fun deleteAllByRecipeId(recipeId: Long)
}
