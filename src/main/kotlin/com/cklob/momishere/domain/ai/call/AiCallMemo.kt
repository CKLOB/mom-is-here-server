package com.cklob.momishere.domain.ai.call

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.Instant

/** 통화 한 번의 요약과 정한 일. 통화를 시작할 때 요약 없이 만들고, 끝난 뒤 AI 서비스에서 가져와 채운다 (ADR 0023). */
@Entity
@Table(name = "ai_call_memo")
class AiCallMemo(
    @Id
    val callId: Long,
    @Column(nullable = false)
    val memberId: Long,
    val cloneId: Long? = null,
    /** null이면 아직 가져오지 못했다. */
    @Column(columnDefinition = "text")
    val summary: String? = null,
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    val decisions: List<String> = emptyList(),
    /** 통화 시작 시각. */
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
)
