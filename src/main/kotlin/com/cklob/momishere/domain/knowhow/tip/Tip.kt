package com.cklob.momishere.domain.knowhow.tip

import com.cklob.momishere.domain.knowhow.family.indexRetryDelay
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.time.LocalDateTime

/** AI 판정 요청이 이만큼 실패하면(약 30분) 그만두고 운영자에게 남긴다. */
private const val MAX_MODERATION_ATTEMPTS = 6

@Entity
@Table(name = "tip")
class Tip(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false, length = 200)
    var title: String,
    @Column(nullable = false, columnDefinition = "text")
    var body: String,
    @Column(length = 500)
    var source: String?,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
) {
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    var reviewStatus: TipReviewStatus = TipReviewStatus.PENDING
        protected set

    @Column(nullable = false)
    var unverified: Boolean = true
        protected set

    @Column(length = 500)
    var hiddenReason: String? = null
        protected set

    /** AI 판정을 요청할 시각. 판정을 기다리지 않으면 null이다. */
    @Column
    var nextModerationAt: Instant? = Instant.now()
        protected set

    @Column(nullable = false)
    var moderationAttempts: Int = 0
        protected set

    /** 운영자가 직접 게시했는지. 신고가 쌓여도 자동으로 내리지 않는다. */
    @Column(nullable = false)
    var operatorPublished: Boolean = false
        protected set

    @Column(nullable = false, updatable = false)
    val createdAt: LocalDateTime = LocalDateTime.now()

    fun isPublic() = reviewStatus == TipReviewStatus.PUBLISHED

    /** [unverified]가 null이면 미검증 표시를 그대로 둔다. 숨김 상태가 아니면 숨김 사유를 비운다. 기다리던 AI 판정은 취소한다. */
    fun review(
        status: TipReviewStatus,
        unverified: Boolean?,
        hiddenReason: String? = null,
        byOperator: Boolean = true,
    ) {
        reviewStatus = status
        operatorPublished = byOperator && status == TipReviewStatus.PUBLISHED
        nextModerationAt = null
        unverified?.let { this.unverified = it }
        this.hiddenReason =
            if (status == TipReviewStatus.HIDDEN) {
                hiddenReason?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
    }

    /** 고친 글은 새 글처럼 다시 검토받는다. */
    fun edit(
        title: String,
        body: String,
        source: String?,
    ) {
        this.title = title
        this.body = body
        this.source = source
        unverified = true
        requestModeration()
    }

    /** 검토 대기로 돌리고 AI 판정을 새로 기다린다. */
    fun requestModeration() {
        reviewStatus = TipReviewStatus.PENDING
        hiddenReason = null
        operatorPublished = false
        moderationAttempts = 0
        nextModerationAt = Instant.now()
    }

    /** AI가 판단하지 못했다. 검토 대기로 두고 운영자가 본다. */
    fun leaveToOperator() {
        nextModerationAt = null
    }

    /** 판정 요청이 실패했다. 간격을 늘려 다시 시도하고, 계속 실패하면 운영자에게 남긴다. */
    fun postponeModeration(now: Instant) {
        moderationAttempts += 1
        nextModerationAt = if (moderationAttempts < MAX_MODERATION_ATTEMPTS) now.plus(indexRetryDelay(moderationAttempts)) else null
    }
}
