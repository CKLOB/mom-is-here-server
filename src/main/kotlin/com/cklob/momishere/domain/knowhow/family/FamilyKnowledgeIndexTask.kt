package com.cklob.momishere.domain.knowhow.family

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** AI 색인으로 보낼 작업. [recipeId]가 null이면 [familyId]의 가족 지식 전체 삭제다. */
@Entity
@Table(name = "family_knowledge_index_task")
class FamilyKnowledgeIndexTask(
    @Column(nullable = false)
    val familyId: Long,
    @Column
    val recipeId: Long? = null,
    @Column(nullable = false)
    var attempts: Int = 0,
    @Column(nullable = false)
    var nextAttemptAt: Instant = Instant.now(),
    @Column(length = 500)
    var lastError: String? = null,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
