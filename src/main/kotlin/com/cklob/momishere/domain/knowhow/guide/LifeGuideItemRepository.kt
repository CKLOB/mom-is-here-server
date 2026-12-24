package com.cklob.momishere.domain.knowhow.guide

import org.springframework.data.jpa.repository.JpaRepository

interface LifeGuideItemRepository : JpaRepository<LifeGuideItem, Long> {
    fun findAllByGuideIdOrderByPosition(guideId: Long): List<LifeGuideItem>

    fun findAllByGuideIdInOrderByPosition(guideIds: Collection<Long>): List<LifeGuideItem>
}
