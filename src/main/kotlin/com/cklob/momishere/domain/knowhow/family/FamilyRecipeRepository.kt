package com.cklob.momishere.domain.knowhow.family

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface FamilyRecipeRepository : JpaRepository<FamilyRecipe, Long> {
    /** 수정·삭제와 승인·거절이 서로의 내용을 덮어쓰지 않게 줄 세운다(SELECT ... FOR UPDATE). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findLockedById(id: Long): FamilyRecipe?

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
