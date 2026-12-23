package com.cklob.momishere.domain.notification

import com.cklob.momishere.domain.auth.MemberLanguage
import org.springframework.transaction.support.TransactionTemplate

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
