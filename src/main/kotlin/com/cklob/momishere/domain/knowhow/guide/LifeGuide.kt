package com.cklob.momishere.domain.knowhow.guide

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "life_guide")
class LifeGuide(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false, length = 200)
    val title: String,
    /** 가이드를 받은 예정 작업이나 가이드에서 만든 작업. */
    @Column
    var routineTaskId: Long? = null,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
