package com.cklob.momishere.domain.connect

import org.springframework.data.jpa.repository.JpaRepository

interface ParentQuestionRepository : JpaRepository<ParentQuestion, Long> {
    fun findAllByAskerMemberIdOrderByIdDesc(askerMemberId: Long): List<ParentQuestion>

    fun findAllByParentMemberIdOrderByIdDesc(parentMemberId: Long): List<ParentQuestion>
}
