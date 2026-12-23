package com.cklob.momishere.domain.knowhow.tip

import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.saveThenPush
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.models.TipModerationRequest
import com.cklob.momishere.global.ai.client.models.TipModerationResponse
import com.cklob.momishere.global.ai.withLanguage
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.data.domain.PageRequest
import org.springframework.http.MediaType
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.time.Instant

/** tip.hidden_reason 길이. */
private const val HIDDEN_REASON_LENGTH = 500

/**
 * 새 팁을 AI 서비스로 판정해 게시하거나 숨긴다. 애매하거나 실패하면 검토 대기로 남긴다 (#208).
 * 신고가 쌓인 팁은 게시한 채로 다시 판정하고, 거절될 때만 숨긴다 (#222).
 */
@Component
@ConditionalOnProperty(name = ["knowhow.tip.auto-review-enabled"], havingValue = "true")
class TipModerationWorker(
    private val tipRepository: TipRepository,
    private val tipRejectionRepository: TipRejectionRepository,
    private val aiServiceClient: AiServiceClient,
    private val memberService: MemberService,
    private val notificationService: NotificationService,
    private val transactionTemplate: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // ponytail: 인스턴스 한 대에서 돈다고 본다. 여러 대면 같은 팁을 두 번 판정할 수 있지만 먼저 반영한 결과만 남는다.
    @Scheduled(fixedDelayString = "PT10S")
    fun flush() {
        tipRepository
            .findDueForModeration(Instant.now(), PageRequest.of(0, BATCH_SIZE))
            .forEach(::moderate)
    }

    private fun moderate(judged: Tip) {
        try {
            if (!judged.rechecking && hasManyRejections(judged.memberId)) {
                transactionTemplate.executeWithoutResult { findUnchanged(judged)?.leaveToOperator() }
                return
            }
            val language = memberService.findLanguage(judged.memberId)
            val request = TipModerationRequest(title = judged.title, body = judged.body, source = judged.source)
            val result =
                requireNotNull(
                    aiServiceClient.call(judged.memberId, AI_READ_TIMEOUT) {
                        it
                            .post()
                            .uri("/v1/tips/moderation")
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(withLanguage(request, language))
                            .retrieve()
                            .body(TipModerationResponse::class.java)
                    },
                )
            transactionTemplate.saveThenPush(notificationService) {
                val tip = findUnchanged(judged)
                if (tip != null) applyVerdict(tip, result)
                // 재판정을 통과한 글은 계속 게시돼 있었으므로 알리지 않는다.
                val changed = tip?.takeIf { it.reviewStatus != judged.reviewStatus }
                Unit to listOfNotNull(changed?.let { notificationService.saveTipReviewed(it, language) })
            }
        } catch (e: Exception) {
            log.warn("Tip moderation failed tipId={} attempts={}", judged.id, judged.moderationAttempts + 1, e)
            transactionTemplate.executeWithoutResult { findUnchanged(judged)?.postponeModeration(Instant.now()) }
        }
    }

    /** 거절된 글을 지우고 다시 올리며 통과할 때까지 되풀이하는 회원인지. 그런 회원의 새 글과 고친 글은 운영자가 본다. */
    private fun hasManyRejections(memberId: Long): Boolean =
        tipRejectionRepository.countByMemberIdAndCreatedAtAfter(memberId, Instant.now().minus(REJECTION_WINDOW)) >= MAX_RECENT_REJECTIONS

    /** 판정하는 사이 글을 고쳤거나 지웠거나 운영자가 먼저 검토했으면 null이다. 그 판정은 버린다. */
    private fun findUnchanged(judged: Tip): Tip? =
        tipRepository.findLockedById(requireNotNull(judged.id))?.takeIf {
            it.nextModerationAt != null &&
                it.reviewStatus == judged.reviewStatus &&
                it.rechecking == judged.rechecking &&
                it.title == judged.title &&
                it.body == judged.body &&
                it.source == judged.source
        }

    private fun applyVerdict(
        tip: Tip,
        result: TipModerationResponse,
    ) {
        when (result.verdict) {
            TipModerationResponse.Verdict.APPROVE -> tip.publishByAi()
            TipModerationResponse.Verdict.REJECT -> {
                tip.hideByAi(result.reason?.take(HIDDEN_REASON_LENGTH))
                tipRejectionRepository.save(TipRejection(memberId = tip.memberId))
            }
            TipModerationResponse.Verdict.UNSURE -> tip.leaveToOperator()
        }
    }

    private companion object {
        const val BATCH_SIZE = 20

        const val MAX_RECENT_REJECTIONS = 5
        val REJECTION_WINDOW: Duration = Duration.ofDays(7)

        // 한 건이 오래 걸려도 뒤의 팁이 많이 밀리지 않게 한다.
        val AI_READ_TIMEOUT: Duration = Duration.ofSeconds(30)
    }
}
