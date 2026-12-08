package com.cklob.momishere.domain.fridge

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 냉장고 사진 분석 한 번. 사진 자체는 저장하지 않는다 (docs/adr/0005-fridge-vision-model.md). */
@Entity
@Table(name = "fridge_scan")
class FridgeScan(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
