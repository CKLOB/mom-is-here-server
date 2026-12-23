package com.cklob.momishere.domain.knowhow.family

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 가족이 등록한 레시피나 생활 팁. 연결된 가족 한 명이 승인하면 추천에 쓰인다. */
@Entity
@Table(name = "family_recipe")
class FamilyRecipe(
    @Column(nullable = false)
    val authorMemberId: Long,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    val kind: FamilyRecipeKind,
    @Column(nullable = false, length = 200)
    var title: String,
    @Column(nullable = false, columnDefinition = "text")
    var body: String,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    var status: ApprovalStatus = ApprovalStatus.PENDING,
    @Column
    var reviewedByMemberId: Long? = null,
    @Column
    var reviewedAt: Instant? = null,
    /** AI 가족 지식 색인에 올린 familyId(부모 회원 ID). 올리지 않았으면 null이다 (ADR 0017). */
    @Column
    var indexFamilyId: Long? = null,
    /** 조리 시간(분). 적지 않았으면 null이다. */
    @Column
    var cookMinutes: Int? = null,
    /** 내용 버전. 고칠 때마다 1씩 오른다. 승인하는 사람이 본 내용과 같은지 확인한다. */
    @Column(nullable = false)
    var version: Int = 1,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
