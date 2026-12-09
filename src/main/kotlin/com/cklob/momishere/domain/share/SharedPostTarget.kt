package com.cklob.momishere.domain.share

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

/** 이 글을 볼 수 있는 사람 한 명. */
@Entity
@Table(name = "shared_post_target")
class SharedPostTarget(
    @Column(nullable = false)
    val postId: Long,
    @Column(nullable = false)
    val targetMemberId: Long,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
