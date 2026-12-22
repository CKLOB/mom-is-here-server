package com.cklob.momishere.domain.ai.clone

import org.springframework.data.jpa.repository.JpaRepository

interface ParentCloneRepository : JpaRepository<ParentClone, Long> {
    fun findAllByChildIdOrParentIdOrderByIdDesc(
        childId: Long,
        parentId: Long,
    ): List<ParentClone>

    fun findAllByChildIdAndParentId(
        childId: Long,
        parentId: Long,
    ): List<ParentClone>

    fun findAllByChildIdInAndParentIdIn(
        childIds: Collection<Long>,
        parentIds: Collection<Long>,
    ): List<ParentClone>

    fun existsByChildIdAndParentIdAndStatusNot(
        childId: Long,
        parentId: Long,
        status: CloneStatus,
    ): Boolean
}

interface CloneInterviewAnswerRepository : JpaRepository<CloneInterviewAnswer, Long> {
    fun findAllByCloneIdOrderByQuestionNoAsc(cloneId: Long): List<CloneInterviewAnswer>

    fun findByCloneIdAndQuestionNo(
        cloneId: Long,
        questionNo: Int,
    ): CloneInterviewAnswer?

    fun deleteAllByCloneId(cloneId: Long)

    fun deleteAllByCloneIdIn(cloneIds: Collection<Long>)
}
