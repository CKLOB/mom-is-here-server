package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.knowhow.guide.CreateGuideReqDto
import com.cklob.momishere.domain.knowhow.guide.GuideService
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.domain.notification.defaultNotificationTitle
import com.cklob.momishere.domain.notification.saveThenPush
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.util.concurrent.Executors

/** 한 번에 함께 만드는 가이드 수. */
private const val BATCH_SIZE = 10

/**
 * 말로 시킨 생활 가이드를 답한 뒤에 만들고 알린다 (#287). 채팅과 통화가 AI를 기다리지 않게 한다.
 * 할 일을 실행 기록에서 찾으므로 만드는 중에 서버를 다시 띄워도 이어서 만든다.
 */
@Component
@ConditionalOnProperty(name = ["ai.actions.enabled"], havingValue = "true")
class GuideActionWorker(
    private val actionRepository: AiActionRepository,
    private val aiActionService: AiActionService,
    private val guideService: GuideService,
    private val notificationService: NotificationService,
    private val memberService: MemberService,
    private val transactionTemplate: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // ponytail: 인스턴스 한 대에서 돈다고 본다. 여러 대면 같은 가이드를 두 번 만들 수 있다. 그때는 FOR UPDATE SKIP LOCKED로 잡는다.
    @Scheduled(fixedDelayString = "PT3S")
    fun flush() {
        val waiting = actionRepository.findAllUnfinishedGuides(BATCH_SIZE)
        if (waiting.isEmpty()) return
        // 닫을 때 모두 끝나기를 기다린다. 하나가 오래 걸려도 함께 시작한 것은 밀리지 않는다.
        Executors.newVirtualThreadPerTaskExecutor().use { executor -> waiting.forEach { executor.execute { create(it) } } }
    }

    private fun create(action: AiAction) {
        val question = action.detail?.command?.title ?: return
        val actionId = requireNotNull(action.id)
        try {
            val guide =
                try {
                    guideService.createGuide(action.memberId, CreateGuideReqDto(question = question))
                } catch (e: Exception) {
                    // 질문이 로그에 남지 않게 예외 종류만 적는다.
                    log.warn("AI action guide failed actionId={} error={}", actionId, e.javaClass.simpleName)
                    // 서버를 내리느라 멈춘 것이면 그대로 두어 다시 띄운 뒤 만든다.
                    if (Thread.currentThread().isInterrupted) return
                    null
                }
            transactionTemplate.saveThenPush(notificationService) {
                val finished = aiActionService.finishGuide(action.memberId, actionId, guide)
                if (!finished && guide != null) guideService.deleteGuide(action.memberId, guide.id)
                Unit to listOfNotNull(if (finished) saveNotice(action.memberId, question, guide?.id) else null)
            }
        } catch (e: Exception) {
            log.warn("AI action guide not saved actionId={} error={}", actionId, e.javaClass.simpleName)
        }
    }

    private fun saveNotice(
        memberId: Long,
        question: String,
        guideId: Long?,
    ): PushMessage? {
        val language = memberService.findLanguage(memberId)
        return notificationService.saveNotice(
            memberId = memberId,
            title = defaultNotificationTitle(language),
            body = guideFinishedMessage(language, question, made = guideId != null),
            kind = NotificationKind.AI,
            deepLink = guideId?.let { "/knowhow/guides/$it" },
        )
    }
}

fun guideFinishedMessage(
    language: MemberLanguage,
    question: String,
    made: Boolean,
): String =
    when (language) {
        MemberLanguage.KO ->
            if (made) "'$question' 생활 가이드를 만들었어요." else "'$question' 생활 가이드를 만들지 못했어요. 다시 말해 주세요."
        MemberLanguage.EN ->
            if (made) "Your guide \"$question\" is ready." else "We couldn't make the guide \"$question\". Please ask again."
        MemberLanguage.JA ->
            if (made) "生活ガイド「$question」ができました。" else "生活ガイド「$question」を作れませんでした。もう一度話してください。"
    }
