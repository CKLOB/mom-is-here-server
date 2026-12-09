package com.cklob.momishere.domain.knowhow.family

import org.springframework.data.jpa.repository.JpaRepository

interface FamilyRecipeRepository : JpaRepository<FamilyRecipe, Long> {
    fun findAllByAuthorMemberIdInOrderByIdDesc(authorMemberIds: Collection<Long>): List<FamilyRecipe>

    fun findAllByAuthorMemberIdInAndStatusOrderByIdDesc(
        authorMemberIds: Collection<Long>,
        status: ApprovalStatus,
    ): List<FamilyRecipe>
}
