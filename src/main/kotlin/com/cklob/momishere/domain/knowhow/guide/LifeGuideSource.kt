package com.cklob.momishere.domain.knowhow.guide

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

/** 가이드를 만들 때 AI 서비스가 근거로 넘긴 공통 지식 출처. */
@Entity
@Table(name = "life_guide_source")
class LifeGuideSource(
    @Column(nullable = false)
    val guideId: Long,
    @Column(nullable = false)
    val position: Int,
    @Column(nullable = false, length = 200)
    val title: String,
    @Column(nullable = false, length = 20)
    val category: String,
    @Column(nullable = false, length = 100)
    val sourceName: String,
    @Column(nullable = false, length = 2048)
    val sourceUrl: String,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
