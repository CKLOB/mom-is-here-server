package com.cklob.momishere.domain.knowhow.guide

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

/** 가이드의 준비물이나 단계. 각 항목이 체크리스트 한 줄이다. */
@Entity
@Table(name = "life_guide_item")
class LifeGuideItem(
    @Column(nullable = false)
    val guideId: Long,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    val kind: GuideItemKind,
    @Column(nullable = false)
    val position: Int,
    @Column(nullable = false, length = MAX_ITEM_LENGTH)
    val content: String,
    @Column
    val knowledgeDocumentId: Long?,
    @Column(nullable = false)
    var checked: Boolean = false,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
