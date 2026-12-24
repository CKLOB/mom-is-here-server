package com.cklob.momishere.domain.ai.websearch

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/** 회원의 "웹에서 찾아보기" 설정. 행이 없으면 켜짐이다. 같은 행의 하루 횟수는 [AiWebSearchRepository]의 SQL로만 읽고 쓴다. */
@Entity
@Table(name = "ai_web_search")
class AiWebSearch(
    @Id
    val memberId: Long,
    @Column(nullable = false)
    val enabled: Boolean = true,
)
