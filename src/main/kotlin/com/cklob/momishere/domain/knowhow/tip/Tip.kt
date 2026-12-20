package com.cklob.momishere.domain.knowhow.tip

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.LocalDateTime

@Entity
@Table(name = "tip")
class Tip(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false, length = 200)
    val title: String,
    @Column(nullable = false, columnDefinition = "text")
    val body: String,
    @Column(length = 500)
    val source: String?,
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

    @Column(nullable = false, updatable = false)
    val createdAt: LocalDateTime = LocalDateTime.now()

    fun isPublic() = reviewStatus == TipReviewStatus.PUBLISHED

    /** [unverified]가 null이면 미검증 표시를 그대로 둔다. 숨김 상태가 아니면 숨김 사유를 비운다. */
    fun review(
        status: TipReviewStatus,
        unverified: Boolean?,
        hiddenReason: String? = null,
    ) {
        reviewStatus = status
        unverified?.let { this.unverified = it }
        this.hiddenReason =
            if (status == TipReviewStatus.HIDDEN) {
                hiddenReason?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
    }
}
