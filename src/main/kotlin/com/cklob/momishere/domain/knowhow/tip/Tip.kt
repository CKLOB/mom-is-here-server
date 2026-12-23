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

/** AI 판정 요청이 이만큼 실패하면(약 이틀) 그만두고 운영자에게 남긴다. AI의 하루 사용량이 소진돼도 풀린 뒤 판정하도록 하루보다 길게 둔다. */
private const val MAX_MODERATION_ATTEMPTS = 54

/** AI가 이만큼 거절한 글은 고쳐도 운영자만 게시할 수 있다. */
private const val MAX_MODERATION_REJECTIONS = 3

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

    @Column(nullable = false)
    var moderationRejections: Int = 0
        protected set

    /** 신고가 쌓여 게시한 채로 재판정을 기다리는지. */
    @Column(nullable = false)
    var rechecking: Boolean = false
        protected set

    /** AI가 거절해 숨겼는지. 숨김 상태인데 false면 운영자가 숨긴 것이다. 운영자가 DB에서 직접 숨겨도 같다. */
    @Column(nullable = false)
    var hiddenByAi: Boolean = false
        protected set

    /** 운영자만 게시할 수 있는지. 글을 고쳐도 풀리지 않고, 운영자가 게시하면 풀린다. */
    @Column(nullable = false)
    var needsOperator: Boolean = false
        protected set

    /** 운영자가 직접 게시했는지. 신고가 쌓여도 자동으로 내리지 않는다. */
    @Column(nullable = false)
    var operatorPublished: Boolean = false
        protected set

    @Column(nullable = false, updatable = false)
    val createdAt: LocalDateTime = LocalDateTime.now()

    /** 운영자 없이는 게시할 수 없는지. 운영자가 숨긴 글도 포함한다. */
    fun awaitsOperator() = needsOperator || (reviewStatus == TipReviewStatus.HIDDEN && !hiddenByAi)

    fun isPublic() = reviewStatus == TipReviewStatus.PUBLISHED

    /** [unverified]가 null이면 미검증 표시를 그대로 둔다. 숨김 상태가 아니면 숨김 사유를 비운다. 기다리던 AI 판정은 취소한다. */
    fun review(
        status: TipReviewStatus,
        unverified: Boolean?,
        hiddenReason: String? = null,
    ) {
        changeStatus(status, hiddenReason)
        unverified?.let { this.unverified = it }
        operatorPublished = status == TipReviewStatus.PUBLISHED
        needsOperator = !operatorPublished
        if (operatorPublished) moderationRejections = 0
    }

    /** AI가 통과시켰다. 사실을 확인한 것은 아니므로 미검증 표시는 그대로 둔다. */
    fun publishByAi() = changeStatus(TipReviewStatus.PUBLISHED)

    /** AI가 거절했다. 조금씩 고쳐 통과할 때까지 되풀이하지 못하게, 여러 번 거절되면 운영자만 게시할 수 있다. */
    fun hideByAi(reason: String?) {
        changeStatus(TipReviewStatus.HIDDEN, reason)
        hiddenByAi = true
        moderationRejections += 1
        if (moderationRejections >= MAX_MODERATION_REJECTIONS) needsOperator = true
    }

    /** 고친 글은 새 글처럼 다시 검토받는다. 운영자가 숨겼거나 운영자에게 넘어간 글은 AI가 게시하지 않고 운영자를 기다린다. */
    fun edit(
        title: String,
        body: String,
        source: String?,
    ) {
        needsOperator = awaitsOperator()
        this.title = title
        this.body = body
        this.source = source
        unverified = true
        operatorPublished = false
        changeStatus(TipReviewStatus.PENDING)
        if (!needsOperator) scheduleModeration()
    }

    /** 신고가 쌓였다. 게시한 채로 AI 판정을 다시 받는다. */
    fun requestRecheck() {
        scheduleModeration()
        rechecking = true
    }

    /** AI가 판단하지 못했다. 상태는 그대로 두고 운영자가 본다. */
    fun leaveToOperator() {
        stopModeration()
        needsOperator = true
    }

    /** 판정 요청이 실패했다. 간격을 늘려 다시 시도하고, 계속 실패하면 운영자에게 남긴다. */
    fun postponeModeration(now: Instant) {
        moderationAttempts += 1
        if (moderationAttempts < MAX_MODERATION_ATTEMPTS) {
            nextModerationAt = now.plus(indexRetryDelay(moderationAttempts))
        } else {
            leaveToOperator()
        }
    }

    private fun changeStatus(
        status: TipReviewStatus,
        reason: String? = null,
    ) {
        reviewStatus = status
        hiddenReason = if (status == TipReviewStatus.HIDDEN) reason?.trim()?.takeIf { it.isNotEmpty() } else null
        hiddenByAi = false
        stopModeration()
    }

    private fun scheduleModeration() {
        moderationAttempts = 0
        nextModerationAt = Instant.now()
    }

    private fun stopModeration() {
        nextModerationAt = null
        rechecking = false
    }
}
