package com.cklob.momishere.domain.connect

import com.cklob.momishere.domain.auth.MemberLanguage
import java.security.SecureRandom
import java.time.Instant

// 0/O, 1/I/L처럼 헷갈리는 글자를 뺀, 사람이 직접 입력하기 좋은 초대 코드 알파벳.
private const val CODE_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
private const val CODE_LENGTH = 8
private val secureRandom = SecureRandom()

fun generateInviteCode(): String =
    (1..CODE_LENGTH)
        .map { CODE_ALPHABET[secureRandom.nextInt(CODE_ALPHABET.length)] }
        .joinToString("")

fun canonicalPair(
    memberA: Long,
    memberB: Long,
): Pair<Long, Long> = if (memberA <= memberB) memberA to memberB else memberB to memberA

/** 부모 초대는 자녀가 보낸다. 그래서 PARENT 초대를 수락한 사람이 부모다. */
fun parentMemberIdOnAccept(
    relationType: RelationType,
    accepterId: Long,
): Long? = if (relationType == RelationType.PARENT) accepterId else null

fun ConnectionResDto.isCounterpartParent(): Boolean = relationType == RelationType.PARENT && parentMemberId == counterpartMemberId

fun isInviteUsable(
    status: InviteStatus,
    expiresAt: Instant,
    now: Instant = Instant.now(),
): Boolean = status == InviteStatus.PENDING && expiresAt.isAfter(now)

fun inviteAcceptedMessage(
    language: MemberLanguage,
    name: String?,
    relationType: RelationType,
): String =
    when (language) {
        MemberLanguage.KO ->
            "${name?.let { "${it}님" } ?: "초대받은 분"}이 초대를 수락했어요. " +
                if (relationType == RelationType.FRIEND) "이제 연결됐어요." else "이제 가족으로 연결됐어요."
        MemberLanguage.EN -> "${name ?: "The person you invited"} accepted your invite. You're now connected."
        MemberLanguage.JA ->
            "${name?.let { "${it}さん" } ?: "招待した方"}が招待を承認しました。" +
                if (relationType == RelationType.FRIEND) "つながりました。" else "家族としてつながりました。"
    }

fun inviteRejectedMessage(
    language: MemberLanguage,
    name: String?,
): String =
    when (language) {
        MemberLanguage.KO -> "${name?.let { "${it}님" } ?: "초대받은 분"}이 초대를 거절했어요. 필요하면 새 초대 링크를 보내 주세요."
        MemberLanguage.EN -> "${name ?: "The person you invited"} declined your invite. Send a new link if needed."
        MemberLanguage.JA -> "${name?.let { "${it}さん" } ?: "招待した方"}が招待を断りました。必要なら新しい招待リンクを送ってください。"
    }

fun disconnectedMessage(
    language: MemberLanguage,
    name: String?,
): String =
    when (language) {
        MemberLanguage.KO -> "${name?.let { "${it}님" } ?: "연결된 분"}과 연결이 끊겼어요."
        MemberLanguage.EN -> "You're no longer connected with ${name ?: "someone"}."
        MemberLanguage.JA -> "${name?.let { "${it}さん" } ?: "連絡先の方"}とのつながりが解除されました。"
    }
