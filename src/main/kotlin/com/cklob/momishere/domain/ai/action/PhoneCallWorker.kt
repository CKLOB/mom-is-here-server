package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.domain.notification.defaultNotificationTitle
import com.cklob.momishere.domain.notification.saveThenPush
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.http.HttpStatus
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.client.HttpClientErrorException
import java.time.Clock
import java.util.concurrent.Executors

private const val MAX_SAID_LENGTH = 300
private const val DEFAULT_OWNER = "엄빠 앱 사용자"

/** 다시 보내면 될 수 있는 4xx. 나머지 4xx는 걸리지 않은 것이다. */
private val RETRYABLE = setOf(HttpStatus.REQUEST_TIMEOUT, HttpStatus.CONFLICT, HttpStatus.TOO_MANY_REQUESTS)

/**
 * 폰이 번호를 알려 준 전화를 걸고, 끝나면 결과를 기록하고 알린다 (#291, ADR 0035).
 * 할 일을 실행 기록에서 찾으므로 통화 중에 서버를 다시 띄워도 이어서 본다.
 */
@Component
@ConditionalOnProperty(name = ["ai.actions.enabled"], havingValue = "true")
class PhoneCallWorker(
    private val actionRepository: AiActionRepository,
    private val aiActionService: AiActionService,
    private val client: PhoneCallClient,
    private val properties: PhoneCallProperties,
    private val notificationService: NotificationService,
    private val memberService: MemberService,
    private val transactionTemplate: TransactionTemplate,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // ponytail: 인스턴스 한 대에서 돈다고 본다. 여러 대여도 requestKey가 같아 두 번 걸리지는 않지만 알림이 두 번 갈 수 있다.
    @Scheduled(fixedDelayString = "PT3S")
    fun flush() {
        val calling = actionRepository.findAllByStateOrderById(AiActionState.CALLING)
        if (calling.isEmpty()) return
        Executors.newVirtualThreadPerTaskExecutor().use { executor -> calling.forEach { executor.execute { advance(it) } } }
    }

    private fun advance(action: AiAction) {
        val actionId = requireNotNull(action.id)
        try {
            val call = action.detail?.device?.call ?: return
            val late = call.startedAt + PHONE_CALL_WINDOW <= clock.instant()
            when {
                late -> finish(action, PhoneCallOutcome.UNKNOWN)
                call.callId == null -> place(action, call)
                else -> check(action, call.callId)
            }
        } catch (e: Exception) {
            // 다음 차례에 다시 한다. 번호와 전할 말이 로그에 남지 않게 예외 종류만 적는다.
            log.warn("AI phone call retry actionId={} error={}", actionId, e.javaClass.simpleName)
        }
    }

    private fun place(
        action: AiAction,
        call: PhoneCall,
    ) {
        val command = requireNotNull(action.detail?.device).command
        // 기다리는 사이에 설정을 껐으면 새로 걸지 않는다.
        if (!properties.usable) return finish(action, PhoneCallOutcome.NOT_CONNECTED)
        val callId =
            try {
                client.place(
                    requestKey = call.requestKey,
                    number = requireNotNull(call.number),
                    ownerName = memberService.findDisplayName(action.memberId)?.ifBlank { null } ?: DEFAULT_OWNER,
                    targetName = requireNotNull(command.name),
                    message = requireNotNull(command.body),
                )
            } catch (e: HttpClientErrorException) {
                if (e.statusCode in RETRYABLE) throw e
                log.warn("AI phone call refused actionId={} status={}", action.id, e.statusCode.value())
                return finish(action, PhoneCallOutcome.NOT_CONNECTED)
            }
        aiActionService.updatePhoneCall(action.memberId, requireNotNull(action.id)) { it.copy(callId = callId) }
    }

    private fun check(
        action: AiAction,
        callId: String,
    ) {
        val outcome =
            when (client.findStatus(callId)) {
                "completed" -> PhoneCallOutcome.ANSWERED
                "busy", "rejected" -> PhoneCallOutcome.BUSY
                "no-answer" -> PhoneCallOutcome.NO_ANSWER
                "failed", "canceled" -> PhoneCallOutcome.NOT_CONNECTED
                else -> return
            }
        if (outcome != PhoneCallOutcome.ANSWERED) return finish(action, outcome)
        val said = client.findSaid(callId) ?: return
        finish(action, outcome, said.joinToString(" ").take(MAX_SAID_LENGTH).ifEmpty { null })
    }

    private fun finish(
        action: AiAction,
        outcome: PhoneCallOutcome,
        said: String? = null,
    ) {
        val memberId = action.memberId
        transactionTemplate.saveThenPush(notificationService) {
            val result =
                aiActionService.updatePhoneCall(memberId, requireNotNull(action.id)) {
                    it.copy(number = null, outcome = outcome, said = said)
                }
            Unit to listOfNotNull(result?.let { saveNotice(memberId, it.text) })
        }
        log.info("AI phone call actionId={} outcome={}", action.id, outcome)
    }

    private fun saveNotice(
        memberId: Long,
        text: String,
    ): PushMessage? {
        val language: MemberLanguage = memberService.findLanguage(memberId)
        // ponytail: 결과의 글은 다른 말로 시킨 일처럼 한국어다. 번역은 말로 시킨 일 전체를 할 때 함께 한다.
        return notificationService.saveNotice(
            memberId = memberId,
            title = defaultNotificationTitle(language),
            body = text,
            kind = NotificationKind.AI,
            deepLink = null,
        )
    }
}
