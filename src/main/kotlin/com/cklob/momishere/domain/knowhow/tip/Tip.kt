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

    @Column(nullable = false, updatable = false)
    val createdAt: LocalDateTime = LocalDateTime.now()

    fun isPublic() = reviewStatus == TipReviewStatus.PUBLISHED

    /** [unverified]가 null이면 미검증 표시를 그대로 둔다. */
    fun review(
        status: TipReviewStatus,
        unverified: Boolean?,
    ) {
        reviewStatus = status
        unverified?.let { this.unverified = it }
    }
}
