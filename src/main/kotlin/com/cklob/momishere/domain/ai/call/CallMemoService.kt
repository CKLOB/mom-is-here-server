package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.domain.ai.memory.MemoryService
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.AiServiceProperties
import com.cklob.momishere.global.ai.client.models.CallMemo
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

/** 통화 요약 저장 설정. 앱 안내와 개인정보처리방침에 요약 저장을 적은 뒤에 켠다. */
@ConfigurationProperties(prefix = "ai.call-memo")
data class CallMemoProperties(
    val enabled: Boolean = false,
)

/** 통화 요약과 정한 일을 지우는 기간. */
val CALL_MEMO_RETENTION: Duration = Duration.ofDays(90)

// AI 서비스가 끝난 통화의 요약을 들고 있는 시간(ai app/calls/memo.py KEEP_SECONDS)이다. 지나면 더 찾지 않는다.
private val AI_KEEP = Duration.ofHours(1)

// 채팅과 통화 시작이 기다리는 호출이라 짧게 둔다.
private val FETCH_TIMEOUT = Duration.ofSeconds(2)
private const val RECENT_CALLS = 3
private const val MAX_SUMMARY_LENGTH = 500
private const val MAX_DECISIONS = 5
private const val MAX_DECISION_LENGTH = 60

/**
 * 끝난 통화의 요약과 정한 일을 AI 서비스에서 가져와 저장하고, 다음 채팅과 통화에 이어 쓰게 한다 (ADR 0023).
 *
 * AI 서비스를 부르는 메서드는 트랜잭션 밖에서 호출한다. 설정이 꺼져 있으면 새로 저장하거나 이어 쓰지 않지만,
 * 이미 저장한 요약은 그대로 보고 지울 수 있고 기간이 지나면 지운다.
 */
@Service
class CallMemoService(
    private val repository: AiCallMemoRepository,
    private val aiServiceClient: AiServiceClient,
    private val properties: CallMemoProperties,
    private val aiProperties: AiServiceProperties,
    private val memoryService: MemoryService,
    private val familyRecipeService: FamilyRecipeService,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * 요약을 남길 통화로 적어 둔다. 통화를 저장하는 트랜잭션 안에서 부른다. 설정이 꺼져 있으면 false다.
     * [familyItemIds]는 통화 맥락에 넣은 지난 답변과 요약의 근거다. 그 말이 이번 요약에 다시 나올 수 있다.
     */
    fun open(
        callId: Long,
        memberId: Long,
        cloneId: Long?,
        familyItemIds: Set<Long>,
    ): Boolean {
        if (!properties.enabled) return false
        repository.save(
            AiCallMemo(
                callId = callId,
                memberId = memberId,
                cloneId = cloneId,
                familyItemIds = familyItemIds.toList(),
                createdAt = clock.instant(),
            ),
        )
        return true
    }

    /** 통화 중에 server가 찾아 준 기록의 근거를 더한다. 그 말이 요약에 나올 수 있다. 요약을 남기지 않는 통화면 아무것도 하지 않는다. */
    fun addFamilyItemIds(
        callId: Long,
        familyItemIds: Set<Long>,
    ) {
        if (familyItemIds.isNotEmpty()) repository.addFamilyItemIds(callId, familyItemIds.toString())
    }

    fun isEnabled(): Boolean = properties.enabled

    /**
     * 다음 대화에 이어 쓸 최근 통화. 부모 클론과 한 통화는 같은 클론([usableCloneId], 지금 쓸 수 있는 것만)과의 대화에만 넣는다.
     * 다른 상대의 답변에 섞이면 클론을 해제하거나 동의를 철회해도 그 말이 남는다.
     * 근거인 가족 팁·레시피 중 하나라도 지금 쓸 수 없거나 근거를 모르는 요약은 뺀다. 근거를 확인하지 못하면 예외를 던진다.
     */
    fun findRecent(
        memberId: Long,
        usableCloneId: Long?,
    ): List<AiCallMemo> {
        if (!properties.enabled) return emptyList()
        collect(repository.findTop3ByMemberIdAndSummaryIsNullOrderByCreatedAtDesc(memberId))
        val memos = findSaved(memberId).filter { (it.cloneId == null || it.cloneId == usableCloneId) && it.familyItemIds != null }
        val usableItemIds = familyRecipeService.findUsableIdsForAi(memberId, memos.flatMap { it.familyItemIds.orEmpty() })
        return memos.filter { usableItemIds.containsAll(it.familyItemIds.orEmpty()) }.take(RECENT_CALLS)
    }

    fun list(memberId: Long): List<CallMemoResDto> {
        if (properties.enabled) collect(repository.findTop3ByMemberIdAndSummaryIsNullOrderByCreatedAtDesc(memberId))
        return findSaved(memberId).map { it.toResDto() }
    }

    /** 아직 가져오지 못한 요약도 지울 수 있다. 지운 뒤에는 가져오지 않는다. */
    fun delete(
        memberId: Long,
        callId: Long,
    ) {
        if (repository.deleteOwned(callId, memberId) == 0) {
            throw ExpectedException("통화 요약을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
        }
    }

    /** 끝난 통화의 요약을 가져오고, 보관 기간이 지났거나 더 찾을 수 없는 것을 지운다. */
    fun sync() {
        val now = clock.instant()
        val deleted =
            repository.deleteOld(
                expiredAt = now - CALL_MEMO_RETENTION,
                giveUpAt = now - aiProperties.callTicketTtl - aiProperties.callMaxDuration - AI_KEEP,
            )
        if (deleted > 0) log.info("AI call memos deleted count={}", deleted)
        // ponytail: 한 번에 50개만 본다. 동시 통화가 그보다 많아지면 끝난 통화부터 보게 바꾼다.
        if (properties.enabled) collect(repository.findTop50BySummaryIsNullOrderByCreatedAtAsc())
    }

    private fun findSaved(memberId: Long) =
        repository.findTop50ByMemberIdAndSummaryIsNotNullAndCreatedAtAfterOrderByCreatedAtDesc(
            memberId,
            clock.instant() - CALL_MEMO_RETENTION,
        )

    // AI 서비스가 답하지 않으면 나머지도 기다리지 않고 다음 차례에 다시 본다.
    private fun collect(pending: List<AiCallMemo>) {
        for (memo in pending) {
            val found =
                try {
                    fetch(memo)
                } catch (e: Exception) {
                    log.warn("AI call memo fetch failed callId={} error={}", memo.callId, e.javaClass.simpleName)
                    return
                } ?: continue
            val summary = found.summary.trim().takeCodePoints(MAX_SUMMARY_LENGTH)
            // 말이 없었거나 위급한 말이 있던 통화는 비어 온다. 남기지 않는다.
            val settled =
                if (summary.isEmpty()) {
                    repository.deletePending(memo.callId)
                } else {
                    repository.fill(memo.callId, summary, toDecisions(found.decisions), toFamilyItemIds(memo, found))
                }
            // 가져오는 동안 회원이 요약을 지웠거나 다른 요청이 먼저 처리했으면 기억하지 않는다.
            if (settled == 1) memoryService.remember(memo.memberId, memo.createdAt, found.memories.orEmpty())
        }
    }

    private fun toDecisions(decisions: List<String>) =
        decisions.map { it.trim().takeCodePoints(MAX_DECISION_LENGTH) }.filter { it.isNotEmpty() }.take(MAX_DECISIONS)

    /** 이어받은 근거와 통화 중 찾은 근거를 합친다. 한쪽이라도 모르면 null이다. 읽을 수 없는 ID는 없는 글(0)로 남겨 그 요약을 쓰지 않게 한다. */
    private fun toFamilyItemIds(
        memo: AiCallMemo,
        found: CallMemo,
    ): List<Long>? {
        val inherited = memo.familyItemIds ?: return null
        val searched = found.familyItemIds ?: return null
        return (inherited + searched.map { it.toLongOrNull() ?: 0L }).distinct()
    }

    /** 통화 중이거나 요약을 만드는 중이면 AI 서비스가 404로 답한다. 오류가 아니라서 null로 돌려준다. */
    private fun fetch(memo: AiCallMemo): CallMemo? =
        aiServiceClient.call(memo.memberId, FETCH_TIMEOUT) { client ->
            client
                .get()
                .uri("/v1/call-summaries/{sid}", memo.callId)
                .exchange { _, response ->
                    when {
                        response.statusCode == HttpStatus.NOT_FOUND -> null
                        response.statusCode.isError -> throw aiServiceClient.toException(response.statusCode.value(), null)
                        else -> response.bodyTo(CallMemo::class.java)
                    }
                }
        }
}

private fun String.takeCodePoints(max: Int): String = substring(0, offsetByCodePoints(0, minOf(max, codePointCount(0, length))))
