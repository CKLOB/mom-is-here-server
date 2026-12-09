package com.cklob.momishere.domain.routine

import org.springframework.data.jpa.repository.JpaRepository

interface RoutineTaskRepository : JpaRepository<RoutineTask, Long> {
    fun findAllByMemberId(memberId: Long): List<RoutineTask>
}
