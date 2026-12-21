package com.cklob.momishere.domain.knowhow

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.LocalDate

@Entity
@Table(name = "knowledge_document")
class KnowledgeDocument(
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    val category: KnowledgeCategory,
    @Column(nullable = false, length = 200)
    val title: String,
    @Column(nullable = false, columnDefinition = "text")
    val body: String,
    @Column(nullable = false, length = 100)
    val sourceName: String,
    @Column(nullable = false, length = 2048)
    val sourceUrl: String,
    @Column(nullable = false)
    val lastVerifiedAt: LocalDate,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
