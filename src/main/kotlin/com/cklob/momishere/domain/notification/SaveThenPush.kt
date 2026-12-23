package com.cklob.momishere.domain.notification

import com.cklob.momishere.domain.auth.MemberLanguage
import org.slf4j.LoggerFactory
import org.springframework.transaction.support.TransactionTemplate

private val log = LoggerFactory.getLogger("com.cklob.momishere.domain.notification.OperatorAlert")

/** 저장과 알림 이력을 함께 커밋한 뒤 트랜잭션 밖에서 푸시한다. 저장이 실패하면 푸시하지 않는다. 부르는 메서드는 NOT_SUPPORTED여야 한다. */
fun <T : Any> TransactionTemplate.saveThenPush(
    notificationService: NotificationService,
    save: () -> Pair<T, List<PushMessage>>,
): T {
    val (result, pushes) = requireNotNull(execute { save() })
    pushes.forEach(notificationService::sendPush)
    return result
}

/** 가족 알림을 받는 사람의 언어로 저장한다. 돌려준 푸시는 커밋한 뒤 보낸다. */
fun NotificationService.saveFamilyNotice(
    memberId: Long,
    language: MemberLanguage,
    body: String,
    deepLink: String = "/family",
): PushMessage? =
    saveNotice(
        memberId = memberId,
        title = defaultNotificationTitle(language),
        body = body,
        kind = NotificationKind.FAMILY,
        deepLink = deepLink,
    )

/** 신고를 확인할 운영자에게 알린다. 신고를 커밋한 뒤에 부른다. 운영자 설정이 잘못돼도 신고한 사람의 요청은 성공해야 하므로 로그만 남긴다. */
fun NotificationService.alertOperators(
    operatorMemberIds: Set<Long>,
    body: String,
) = operatorMemberIds.forEach { operatorId ->
    try {
        saveNotice(
            memberId = operatorId,
            title = defaultNotificationTitle(MemberLanguage.KO),
            body = body,
            kind = NotificationKind.AI,
        )?.let(::sendPush)
    } catch (e: Exception) {
        log.warn("Failed to alert operator memberId={}", operatorId, e)
    }
}
