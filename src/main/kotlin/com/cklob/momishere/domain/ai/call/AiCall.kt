package com.cklob.momishere.domain.ai.call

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

/** AI 엄빠 통화 한 번의 기록. 음성과 대화 내용은 저장하지 않고 시간과 응답 지연 지표만 남긴다. 요약은 [AiCallMemo]에 따로 둔다. */
@Entity
@Table(name = "ai_call")
class AiCall(
    @Column(nullable = false)
    val memberId: Long,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    val persona: CallPersona,
    @Column(nullable = false, length = 100)
    val model: String,
    @Column(nullable = false)
    val setupLatencyMs: Int,
    @Column(nullable = false)
    val startedAt: Instant = Instant.now(),
    /** 통화를 시작한 앱이 할 수 있다고 알린 일의 이름. 폰 명령을 모르는 앱이면 null이다. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    val deviceCapabilities: List<String>? = null,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
) {
    var endedAt: Instant? = null
        protected set

    @Column(nullable = false)
    var turnCount: Int = 0
        protected set

    @Column(nullable = false)
    var bargeInCount: Int = 0
        protected set

    var avgLatencyMs: Int? = null
        protected set

    // 기본 이름 규칙은 숫자 앞에 밑줄을 넣지 않아 p95latency_ms가 된다.
    @Column(name = "p95_latency_ms")
    var p95LatencyMs: Int? = null
        protected set

    var maxLatencyMs: Int? = null
        protected set

    @Column(nullable = false)
    var autoEnded: Boolean = false
        protected set

    /** 처음 한 번만 기록한다. 이미 끝난 통화에 다시 종료를 보내면 바꾸지 않는다. */
    fun end(
        latency: LatencySummary,
        bargeInCount: Int,
        endedAt: Instant = Instant.now(),
    ) {
        if (this.endedAt != null) return
        this.endedAt = endedAt
        this.turnCount = latency.count
        this.bargeInCount = bargeInCount
        this.avgLatencyMs = latency.avgMs
        this.p95LatencyMs = latency.p95Ms
        this.maxLatencyMs = latency.maxMs
    }

    /** 앱이 종료를 보내지 않은 통화를 닫는다. 실제 종료 시각을 모르므로 가능한 마지막 종료 시각을 넣고 지연 지표는 비워 둔다. */
    fun autoEnd(latestEnd: Instant) {
        if (this.endedAt != null) return
        this.endedAt = latestEnd
        this.autoEnded = true
    }
}
