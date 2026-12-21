package com.cklob.momishere.domain.knowhow.family

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface FamilyRecipeRepository : JpaRepository<FamilyRecipe, Long> {
    fun findAllByAuthorMemberIdInOrderByIdDesc(authorMemberIds: Collection<Long>): List<FamilyRecipe>

    fun findAllByAuthorMemberIdInAndStatusOrderByIdDesc(
        authorMemberIds: Collection<Long>,
        status: ApprovalStatus,
    ): List<FamilyRecipe>

    fun findAllByIndexFamilyIdIn(familyIds: Collection<Long>): List<FamilyRecipe>

    fun findAllByIndexFamilyIdNotNull(): List<FamilyRecipe>

    /** 색인에 올라간 항목 중 [memberId]가 가족이거나 작성자이거나 승인한 사람인 것. */
    @Query(
        "select r from FamilyRecipe r where r.indexFamilyId is not null and " +
            "(r.indexFamilyId = :memberId or r.authorMemberId = :memberId or r.reviewedByMemberId = :memberId)",
    )
    fun findIndexedInvolving(
        @Param("memberId") memberId: Long,
    ): List<FamilyRecipe>
}
