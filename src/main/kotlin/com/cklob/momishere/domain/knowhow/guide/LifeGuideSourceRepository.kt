package com.cklob.momishere.domain.knowhow.guide

import org.springframework.data.jpa.repository.JpaRepository

interface LifeGuideSourceRepository : JpaRepository<LifeGuideSource, Long> {
    fun findAllByGuideIdOrderByPosition(guideId: Long): List<LifeGuideSource>

    fun findAllByGuideIdInOrderByPosition(guideIds: Collection<Long>): List<LifeGuideSource>
}
