package com.cklob.momishere.domain.routine

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 세탁·청소·분리수거 같은 반복 작업이나 한 번만 할 일의 정체성. 주기·다음 예정일은 pattern 도메인(LIV-01)이 추정·보관한다. */
@Entity
@Table(name = "routine_task")
class RoutineTask(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false, length = 50)
    var name: String,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    val category: RoutineCategory,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
    @Column(length = 100)
    var location: String? = null,
)
