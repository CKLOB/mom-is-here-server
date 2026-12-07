package com.cklob.momishere.domain.knowhow

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor

interface KnowledgeDocumentRepository :
    JpaRepository<KnowledgeDocument, Long>,
    JpaSpecificationExecutor<KnowledgeDocument>
