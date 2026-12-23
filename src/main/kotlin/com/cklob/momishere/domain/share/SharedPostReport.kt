package com.cklob.momishere.domain.share

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * 받은 소식 신고 한 건. 글쓴이가 나중에 소식을 고치거나 지워도 확인할 수 있게 신고한 때의 글과 사진을 복사해 둔다.
 * 운영자만 DB에서 본다. 회원에게 내려주지 않는다. 글쓴이나 신고한 회원이 탈퇴하면 ON DELETE CASCADE로 지워진다.
 */
@Entity
@Table(name = "shared_post_report")
class SharedPostReport(
    @Column(nullable = false)
    val postId: Long,
    @Column(nullable = false)
    val authorMemberId: Long,
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false, length = 500)
    val reason: String,
    @Column(nullable = false, length = 500)
    val caption: String,
    @Column
    val imageData: ByteArray? = null,
    @Column(length = 50)
    val imageContentType: String? = null,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
