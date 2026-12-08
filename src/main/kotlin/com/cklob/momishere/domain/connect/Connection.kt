package com.cklob.momishere.domain.connect

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** memberLowId < memberHighId로 정규화한 상호 수락 연결. */
@Entity
@Table(name = "connection")
class Connection(
    @Column(nullable = false)
    val memberLowId: Long,
    @Column(nullable = false)
    val memberHighId: Long,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    val relationType: RelationType,
    @Column(nullable = false)
    var canShareDaily: Boolean = true,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
