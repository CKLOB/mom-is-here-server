package com.cklob.momishere.domain.ai.memory

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 기억하는 사실의 종류. AI 서비스 `MemoryFact.kind`와 이름이 같다. 여기에 없는 종류는 저장하지 않는다. */
enum class MemoryKind(
    val label: String,
    /** 하나만 두는 종류. 새로 말하면 앞의 것을 바꾼다. */
    val single: Boolean,
) {
    FOOD_AVOID("못 먹거나 안 먹는 음식", single = false),
    FOOD_LIKE("좋아하는 음식", single = false),
    HOME_TYPE("사는 집", single = true),
    WASHER("집에 있는 세탁기", single = true),
    COOKTOP("집에 있는 조리기구", single = true),
}

/** 회원이 자기 이야기로 말한 오래가는 생활 사실 하나 (ADR 0025). */
@Entity
@Table(name = "ai_memory")
class AiMemory(
    @Column(nullable = false)
    val memberId: Long,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    val kind: MemoryKind,
    @Column(nullable = false, length = 64)
    val contentHash: String,
    /** 음식이나 물건 이름. null이면 회원이 지운 것이라 다시 저장하지 않는다. */
    @Column(length = 40)
    val content: String?,
    @Column(nullable = false)
    val createdAt: Instant,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
