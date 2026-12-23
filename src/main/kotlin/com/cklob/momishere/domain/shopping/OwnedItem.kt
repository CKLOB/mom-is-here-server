package com.cklob.momishere.domain.shopping

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.time.LocalDate

/** 사용자가 집에 있다고 확인한 물품. 레시피 기준 부족 재료 계산에서 뺀다. */
@Entity
@Table(name = "owned_item")
class OwnedItem(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false, length = 100)
    val name: String,
    @Column(nullable = false)
    val confirmedAt: Instant = Instant.now(),
    @Column
    var expiresOn: LocalDate? = null,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
