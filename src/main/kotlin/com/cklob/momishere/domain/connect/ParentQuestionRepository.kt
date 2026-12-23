package com.cklob.momishere.domain.connect

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock

interface ParentQuestionRepository : JpaRepository<ParentQuestion, Long> {
    /** 답변과 삭제가 동시에 들어와도 먼저 온 쪽만 처리하게 줄 세운다(SELECT ... FOR UPDATE). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findLockedById(id: Long): ParentQuestion?

    fun findAllByAskerMemberIdOrderByIdDesc(askerMemberId: Long): List<ParentQuestion>

    fun findAllByParentMemberIdOrderByIdDesc(parentMemberId: Long): List<ParentQuestion>
}
