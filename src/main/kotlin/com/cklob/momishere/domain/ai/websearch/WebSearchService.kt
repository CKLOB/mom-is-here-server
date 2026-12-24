package com.cklob.momishere.domain.ai.websearch

import com.cklob.momishere.domain.ai.context.KST
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate

/** 대화 중 웹에서 찾아 답하기 (ADR 0033). 개인정보 안내에 찾을 말이 밖으로 나간다는 것을 적은 뒤에 켠다. */
@ConfigurationProperties(prefix = "ai.web-search")
data class WebSearchProperties(
    val enabled: Boolean = false,
    /** 회원 한 명이 한국 날짜로 하루에 찾는 횟수. */
    val dailyLimit: Int = 20,
)

/** 찾는 일은 AI 서비스가 한다. server는 찾아도 되는지와 횟수만 안다. 무엇을 찾았는지는 받지 않는다. */
@Service
class WebSearchService(
    private val repository: AiWebSearchRepository,
    private val properties: WebSearchProperties,
    private val clock: Clock = Clock.systemUTC(),
) {
    @Transactional(readOnly = true)
    fun get(memberId: Long): WebSearchSettingResDto = toResDto(repository.findByIdOrNull(memberId)?.enabled ?: true)

    @Transactional
    fun update(
        memberId: Long,
        enabled: Boolean,
    ): WebSearchSettingResDto {
        repository.saveEnabled(memberId, enabled)
        return toResDto(enabled)
    }

    /**
     * 서버 설정, 회원 설정, 하루 한도가 모두 맞으면 [count]번을 먼저 세고 센 날짜를 준다. 하나라도 아니면 null이고 찾지 않는다.
     * AI가 답한 뒤에 세면 동시에 보낸 요청이 모두 한도를 지나간다.
     */
    @Transactional
    fun reserve(
        memberId: Long,
        count: Int = 1,
    ): LocalDate? {
        if (!properties.enabled || count > properties.dailyLimit) return null
        val today = LocalDate.now(clock.withZone(KST))
        return today.takeIf { repository.reserve(memberId, it, count, properties.dailyLimit) > 0 }
    }

    /** [reserve]로 [usedOn]에 센 한 번을 찾지 않았으므로 돌려준다. */
    @Transactional
    fun release(
        memberId: Long,
        usedOn: LocalDate,
    ) {
        repository.release(memberId, usedOn)
    }

    private fun toResDto(enabled: Boolean) = WebSearchSettingResDto(enabled = enabled, available = properties.enabled)
}
