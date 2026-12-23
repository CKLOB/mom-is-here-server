package com.cklob.momishere.domain.ai.clone

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.transaction.annotation.Transactional

interface ParentCloneRepository : JpaRepository<ParentClone, Long> {
    // 끄기와 승인·해제가 겹쳐도 서로의 변경을 옛 값으로 덮어쓰지 않게 한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findLockedById(id: Long): ParentClone?

    fun findAllByChildIdAndPausedAtIsNotNull(childId: Long): List<ParentClone>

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
