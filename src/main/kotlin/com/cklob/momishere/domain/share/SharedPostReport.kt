package com.cklob.momishere.domain.share

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 받은 소식 신고 한 건. 글쓴이가 나중에 글을 고쳐도 확인할 수 있게 신고한 때의 글을 함께 둔다. */
@Entity
@Table(name = "shared_post_report")
class SharedPostReport(
    @Column(nullable = false)
    val postId: Long,
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false, length = 500)
    val reason: String,
    @Column(nullable = false, length = 500)
    val caption: String,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
