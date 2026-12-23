package com.cklob.momishere.domain.knowhow.guide

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository

interface LifeGuideRepository : JpaRepository<LifeGuide, Long> {
    fun findByMemberIdOrderByIdDesc(
        memberId: Long,
        pageable: Pageable,
    ): Page<LifeGuide>
}
