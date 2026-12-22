package com.cklob.momishere.domain.share

import org.springframework.data.jpa.repository.JpaRepository

interface SharedPostTargetRepository : JpaRepository<SharedPostTarget, Long> {
    fun findAllByPostId(postId: Long): List<SharedPostTarget>

    fun findAllByPostIdIn(postIds: Collection<Long>): List<SharedPostTarget>

    fun findAllByTargetMemberId(targetMemberId: Long): List<SharedPostTarget>

    fun findAllByTargetMemberIdIn(targetMemberIds: Collection<Long>): List<SharedPostTarget>

    fun deleteAllByPostId(postId: Long)
}
