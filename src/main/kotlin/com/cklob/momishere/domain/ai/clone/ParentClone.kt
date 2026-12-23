package com.cklob.momishere.domain.ai.clone

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.Instant

/** 클론 생성 단계. 초대 → 동의 → 인터뷰 → 검토 → 활성, 어느 단계에서나 해제할 수 있다. */
enum class CloneStatus {
    INVITED,
    CONSENTED,
    INTERVIEWING,
    REVIEWING,
    ACTIVE,
    RELEASED,
}

/** 클론이 된 부모의 호칭. AI 서비스 `ParentProfile.label`(엄마·아빠)로 보낸다. */
enum class ParentLabel(
    val label: String,
) {
    MOM("엄마"),
    DAD("아빠"),
}

enum class ProfileCategory(
    val label: String,
) {
    LIFESTYLE("생활 방식"),
    ADVICE("조언"),
    EXPRESSION("표현"),
}

/** 부모 인터뷰에서 나온 프로필 항목. quote는 부모 답변에서 그대로 옮긴 구절이고, summary는 AI가 쓴 요약이다. */
data class CloneProfileItem(
    val id: Int,
    val category: ProfileCategory,
    val summary: String,
    val quote: String,
    val questionNo: Int,
)

/** 자녀가 요청하고 부모가 동의·인터뷰·승인해 만드는 실제 부모 기반 AI 클론. */
@Entity
@Table(name = "parent_clone")
class ParentClone(
    @Column(nullable = false)
    val childId: Long,
    @Column(nullable = false)
    val parentId: Long,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    val parentLabel: ParentLabel,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    var status: CloneStatus = CloneStatus.INVITED,
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    var draftProfile: List<CloneProfileItem> = emptyList(),
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    var approvedProfile: List<CloneProfileItem> = emptyList(),
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Column(nullable = false)
    var updatedAt: Instant = Instant.now(),
    /** 부모가 사용을 끈 시각. 켜져 있으면 null이다. 해제해도 남긴다([CloneService.findPausedParentIds]). */
    @Column
    var pausedAt: Instant? = null,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
) {
    fun apply(action: CloneAction) {
        status = nextStatus(status, action)
        updatedAt = Instant.now()
    }
}

@Entity
@Table(name = "clone_interview_answer")
class CloneInterviewAnswer(
    @Column(nullable = false)
    val cloneId: Long,
    @Column(nullable = false)
    val questionNo: Int,
    @Column(nullable = false, length = 200)
    val question: String,
    @Column(nullable = false, columnDefinition = "text")
    var answer: String,
    @Column(nullable = false)
    var answeredAt: Instant = Instant.now(),
    /** 활성 클론에 더했거나 고친 뒤 부모가 아직 승인하지 않은 답변이다. */
    @Column(nullable = false)
    var pending: Boolean = false,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
