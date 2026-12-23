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
import org.springframework.http.MediaType
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.time.Instant

/** tip.hidden_reason 길이. */
private const val HIDDEN_REASON_LENGTH = 500

/** 검토 대기 중인 팁을 AI 서비스로 판정해 게시하거나 숨긴다. 애매하거나 실패하면 검토 대기로 남긴다 (#208). */
@Component
@ConditionalOnProperty(name = ["knowhow.tip.auto-review-enabled"], havingValue = "true")
class TipModerationWorker(
    private val tipRepository: TipRepository,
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
            .findTop20ByReviewStatusAndNextModerationAtLessThanEqualOrderByNextModerationAtAsc(TipReviewStatus.PENDING, Instant.now())
            .forEach(::moderate)
    }

    private fun moderate(judged: Tip) {
        try {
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
                Unit to listOfNotNull(tip?.let { notificationService.saveTipReviewed(it, language) })
            }
        } catch (e: Exception) {
            log.warn("Tip moderation failed tipId={} attempts={}", judged.id, judged.moderationAttempts + 1, e)
            transactionTemplate.executeWithoutResult { findUnchanged(judged)?.postponeModeration(Instant.now()) }
        }
    }

    /** 판정하는 사이 글을 고쳤거나 지웠거나 운영자가 먼저 검토했으면 null이다. 그 판정은 버린다. */
    private fun findUnchanged(judged: Tip): Tip? =
        tipRepository.findLockedById(requireNotNull(judged.id))?.takeIf {
            it.reviewStatus == TipReviewStatus.PENDING &&
                it.nextModerationAt != null &&
                it.title == judged.title &&
                it.body == judged.body &&
                it.source == judged.source
        }

    // AI 통과는 사실 확인이 아니므로 미검증 표시는 그대로 둔다.
    private fun applyVerdict(
        tip: Tip,
        result: TipModerationResponse,
    ) = when (result.verdict) {
        TipModerationResponse.Verdict.APPROVE -> tip.review(TipReviewStatus.PUBLISHED, unverified = null, byOperator = false)
        TipModerationResponse.Verdict.REJECT ->
            tip.review(
                TipReviewStatus.HIDDEN,
                unverified = null,
                hiddenReason = result.reason?.take(HIDDEN_REASON_LENGTH),
                byOperator = false,
            )
        TipModerationResponse.Verdict.UNSURE -> tip.leaveToOperator()
    }

    private companion object {
        // 한 건이 오래 걸려도 뒤의 팁이 많이 밀리지 않게 한다.
        val AI_READ_TIMEOUT: Duration = Duration.ofSeconds(30)
    }
}
