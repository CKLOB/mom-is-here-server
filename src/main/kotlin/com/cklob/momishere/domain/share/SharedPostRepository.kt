package com.cklob.momishere.domain.share

import org.springframework.data.jpa.repository.JpaRepository

interface SharedPostRepository : JpaRepository<SharedPost, Long> {
    fun findAllByAuthorMemberId(authorMemberId: Long): List<SharedPost>
}
