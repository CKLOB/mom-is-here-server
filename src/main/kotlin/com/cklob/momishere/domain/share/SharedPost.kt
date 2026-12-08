package com.cklob.momishere.domain.share

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Lob
import jakarta.persistence.Table
import java.time.Instant

/** 사진·일상 소식 한 건. 사진은 지금은 DB에 직접 저장한다 (docs/adr/0006-shared-post-image-storage.md). */
@Entity
@Table(name = "shared_post")
class SharedPost(
    @Column(nullable = false)
    val authorMemberId: Long,
    @Column(nullable = false, length = 500)
    val caption: String,
    @Lob
    @Column
    var imageData: ByteArray? = null,
    @Column(length = 50)
    var imageContentType: String? = null,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
