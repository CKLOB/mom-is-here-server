package com.cklob.momishere.domain.connect

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 사용자가 승인해 실제 부모에게 보낸 질문과 부모의 답변. AI 답변은 aiAnswer에 따로 담는다. */
@Entity
@Table(name = "parent_question")
class ParentQuestion(
    @Column(nullable = false)
    val askerMemberId: Long,
    @Column(nullable = false)
    val parentMemberId: Long,
    @Column(nullable = false, length = 1000)
    val question: String,
    @Column(columnDefinition = "text")
    val aiAnswer: String? = null,
    @Column(columnDefinition = "text")
    var parentAnswer: String? = null,
    @Column
    var answeredAt: Instant? = null,
    @Column
    var familyRecipeId: Long? = null,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
