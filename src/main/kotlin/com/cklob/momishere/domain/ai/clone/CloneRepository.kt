package com.cklob.momishere.domain.ai.clone

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.transaction.annotation.Transactional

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
    // 트랜잭션 밖(NOT_SUPPORTED)에서 불려도 조회가 끝나면 커넥션을 돌려준다. 파생 쿼리에는 기본 트랜잭션이 없다.
    @Transactional(readOnly = true)
    fun findAllByCloneIdOrderByQuestionNoAsc(cloneId: Long): List<CloneInterviewAnswer>

    fun findByCloneIdAndQuestionNo(
        cloneId: Long,
        questionNo: Int,
    ): CloneInterviewAnswer?

    fun deleteAllByCloneId(cloneId: Long)

    fun deleteAllByCloneIdIn(cloneIds: Collection<Long>)
}
