package com.cklob.momishere.domain.knowhow.tip

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.domain.notification.defaultNotificationTitle
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus

/** 신고가 이만큼 쌓일 때마다 다시 판정한다. 한 회원은 같은 팁을 한 번만 신고할 수 있다. */
const val REPORTS_PER_RECHECK = 3

fun requireNoPersonalData(reqDto: CreateTipReqDto) {
    if (listOfNotNull(reqDto.title, reqDto.body, reqDto.source).any(::containsPersonalData)) {
        throw ExpectedException("전화번호나 이메일 주소는 팁에 올릴 수 없습니다.", HttpStatus.BAD_REQUEST)
    }
}

/** 게시되거나 숨겨졌다고 글쓴이의 언어로 알림을 저장한다. 검토 대기면 알리지 않는다. 돌려준 푸시는 커밋한 뒤 보낸다. */
fun NotificationService.saveTipReviewed(
    tip: Tip,
    language: MemberLanguage,
): PushMessage? {
    if (tip.reviewStatus == TipReviewStatus.PENDING) return null
    return saveNotice(
        memberId = tip.memberId,
        title = defaultNotificationTitle(language),
        body = tipReviewedMessage(language, published = tip.isPublic()),
        kind = NotificationKind.AI,
        deepLink = "/knowhow/mine",
    )
}

fun tipReviewedMessage(
    language: MemberLanguage,
    published: Boolean,
): String =
    when (language) {
        MemberLanguage.KO ->
            if (published) {
                "팁이 공개됐어요. 다른 사람들도 볼 수 있어요."
            } else {
                "팁을 공개하지 않았어요. 내가 쓴 팁에서 이유를 확인해 주세요."
            }
        MemberLanguage.EN -> if (published) "Your tip is now public." else "Your tip wasn't published. See why in My tips."
        MemberLanguage.JA ->
            if (published) {
                "ティップが公開されました。"
            } else {
                "ティップは公開されませんでした。「自分のティップ」で理由を確認してください。"
            }
    }
