package com.cklob.momishere.domain.ai.memory

import com.cklob.momishere.domain.consent.ConsentRevokedEvent
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.global.ai.client.models.MemoryFact
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.event.EventListener
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant

/** 오래 기억하기 설정. 앱의 동의 화면과 개인정보처리방침에 기억하는 내용을 적은 뒤에 켠다. */
@ConfigurationProperties(prefix = "ai.memory")
data class MemoryProperties(
    val enabled: Boolean = false,
)

/**
 * 회원이 채팅과 통화에서 말한 오래가는 생활 사실을 저장하고 다음 대화에 쓴다 (ADR 0025).
 *
 * 서버 설정이 켜져 있고 회원이 [ConsentType.AI_MEMORY]에 동의했을 때만 저장하고 쓴다. 보기와 지우기는 언제나 된다.
 */
@Service
class MemoryService(
    private val repository: AiMemoryRepository,
    private val consentService: ConsentService,
    private val properties: MemoryProperties,
    private val transactionTemplate: TransactionTemplate,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** 이번 대화에서 기억할 사실을 뽑을지. 확인하지 못하면 뽑지 않고 대화는 그대로 한다. 트랜잭션 밖에서 부른다. */
    fun isActive(memberId: Long): Boolean =
        properties.enabled &&
            try {
                consentService.isAgreed(memberId, ConsentType.AI_MEMORY)
            } catch (e: Exception) {
                log.warn("AI memory consent lookup failed error={}", e.javaClass.simpleName)
                false
            }

    fun listForAi(memberId: Long): List<String> = if (isActive(memberId)) list(memberId).map { it.text } else emptyList()

    fun list(memberId: Long): List<MemoryResDto> =
        repository.findAllByMemberIdAndContentIsNotNullOrderByCreatedAtDescIdDesc(memberId).mapNotNull { memory ->
            memory.content?.let {
                MemoryResDto(requireNotNull(memory.id), memory.kind, it, toMemoryText(memory.kind, it), memory.createdAt)
            }
        }

    /**
     * [saidAt]에 시작한 채팅이나 통화에서 들은 사실을 저장한다. 답변과 통화 요약을 저장한 뒤 트랜잭션 밖에서 부른다.
     *
     * 실패해도 답변을 막지 않는다. 내용이 로그에 남지 않게 예외 종류만 적는다.
     */
    fun remember(
        memberId: Long,
        saidAt: Instant,
        facts: List<MemoryFact>,
    ) {
        if (!properties.enabled || facts.isEmpty()) return
        try {
            transactionTemplate.executeWithoutResult { store(memberId, saidAt, facts) }
        } catch (e: Exception) {
            log.warn("AI memory save failed error={}", e.javaClass.simpleName)
        }
    }

    private fun store(
        memberId: Long,
        saidAt: Instant,
        facts: List<MemoryFact>,
    ) {
        repository.lockByMemberId(memberId)
        // 말한 뒤에 철회했으면 그 뒤 다시 동의했더라도 저장하지 않는다.
        val agreedAt = consentService.agreedAt(memberId, ConsentType.AI_MEMORY)
        if (agreedAt == null || agreedAt > saidAt) return
        val saved = repository.findAllByMemberId(memberId)
        val merged = mergeMemories(memberId, saved, facts, clock.instant())
        repository.deleteAllInBatch(saved - merged.toSet())
        repository.saveAll(merged - saved.toSet())
    }

    /** 내용을 지우고 다시 저장하지 않게 해시만 남긴다. */
    @Transactional
    fun delete(
        memberId: Long,
        memoryId: Long,
    ) {
        repository.lockByMemberId(memberId)
        if (repository.forget(memoryId, memberId) == 0) throw ExpectedException("기억한 내용을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
    }

    @Transactional
    fun deleteAll(memberId: Long) {
        repository.lockByMemberId(memberId)
        repository.forgetAll(memberId)
    }

    /** 동의를 철회하면 같은 트랜잭션에서 기억을 지운다. */
    @EventListener
    @Transactional
    fun onConsentRevoked(event: ConsentRevokedEvent) {
        if (event.consentType != ConsentType.AI_MEMORY) return
        repository.lockByMemberId(event.memberId)
        repository.deleteRemembered(event.memberId)
    }
}
