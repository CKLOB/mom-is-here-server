package com.cklob.momishere.domain.knowhow.family

import org.springframework.data.jpa.repository.JpaRepository

interface FamilyKnowledgeIndexTaskRepository : JpaRepository<FamilyKnowledgeIndexTask, Long> {
    fun findAllByOrderByIdAsc(): List<FamilyKnowledgeIndexTask>
}
