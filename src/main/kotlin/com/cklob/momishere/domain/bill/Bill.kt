package com.cklob.momishere.domain.bill

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.time.LocalDate

/** 매달 내는 공과금·월세. 날짜만 알리고 결제는 하지 않는다. */
@Entity
@Table(name = "bill")
class Bill(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false, length = 50)
    var name: String,
    @Column
    var amount: Long? = null,
    @Column(nullable = false)
    var dayOfMonth: Int,
    @Column(nullable = false)
    var remindDaysBefore: Int = 3,
    /** 이 납부일까지는 냈다. */
    @Column
    var paidThrough: LocalDate? = null,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
