package com.cklob.momishere.domain.knowhow.tip

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

@Entity
@Table(name = "tip_save")
class TipSave(
    @Column(nullable = false)
    val tipId: Long,
    @Column(nullable = false)
    val memberId: Long,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
