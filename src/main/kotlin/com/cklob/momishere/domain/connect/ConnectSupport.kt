package com.cklob.momishere.domain.connect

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
