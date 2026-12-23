package com.cklob.momishere.domain.share

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.connect.ConnectionResDto

const val MAX_IMAGE_BYTES = 5 * 1024 * 1024

/**
 * 글쓴이 본인이거나, 공개 대상이면서 글쓴이가 지금도 나에게 일상을 공유해야 볼 수 있다.
 * 연결을 끊거나 글쓴이가 일상 공유를 끄면 공개 대상 행이 남아 있어도 볼 수 없다. 보는 사람의 설정은 상관없다.
 */
fun canView(
    viewerMemberId: Long,
    authorMemberId: Long,
    targetMemberIds: Collection<Long>,
    sharingAuthorIds: Collection<Long>,
): Boolean = viewerMemberId == authorMemberId || (viewerMemberId in targetMemberIds && authorMemberId in sharingAuthorIds)

/** 내가 일상 공유를 켜서 내 소식을 보낼 수 있는 상대. */
fun shareableMemberIdsOf(connections: Collection<ConnectionResDto>): List<Long> =
    connections.filter { it.canShareDaily }.map { it.counterpartMemberId }

/** 나에게 일상 공유를 켜서 내가 소식을 볼 수 있는 상대. */
fun sharingAuthorIdsOf(connections: Collection<ConnectionResDto>): List<Long> =
    connections.filter { it.counterpartSharesDaily }.map { it.counterpartMemberId }

/** 아직 연결되지 않은 대상만 남긴다. 비어 있으면 전부 연결된 사람이다. */
fun findUnconnectedTargets(
    targetMemberIds: Collection<Long>,
    connectedMemberIds: Collection<Long>,
): List<Long> = targetMemberIds.filterNot { it in connectedMemberIds }

/** 한 사람이 쓴 글에서 다른 사람이 공개 대상인 행만 고른다. 방향은 양쪽 모두 본다. */
fun targetsBetween(
    targets: Collection<SharedPostTarget>,
    authorIdByPostId: Map<Long, Long>,
    memberA: Long,
    memberB: Long,
): List<SharedPostTarget> =
    targets.filter {
        val authorId = authorIdByPostId[it.postId]
        (authorId == memberA && it.targetMemberId == memberB) || (authorId == memberB && it.targetMemberId == memberA)
    }

fun isImageTooLarge(sizeBytes: Int): Boolean = sizeBytes > MAX_IMAGE_BYTES

/** svg처럼 스크립트를 담을 수 있는 타입은 넣지 않는다. 응답 Content-Type이 그대로 이 값이 된다. */
private val ALLOWED_IMAGE_TYPES = setOf("image/jpeg", "image/png", "image/gif", "image/webp", "image/heic", "image/heif")

/** 허용한 이미지 타입이면 파라미터를 뗀 소문자 타입을, 아니면 null을 돌려준다. */
fun toAllowedImageType(contentType: String): String? =
    contentType
        .substringBefore(';')
        .trim()
        .lowercase()
        .takeIf { it in ALLOWED_IMAGE_TYPES }

fun newPostMessage(
    language: MemberLanguage,
    authorName: String?,
): String =
    when (language) {
        MemberLanguage.KO -> "${authorName?.let { "${it}님" } ?: "연결된 분"}이 새 소식을 올렸어요."
        MemberLanguage.EN -> "${authorName ?: "Someone you're connected with"} shared an update."
        MemberLanguage.JA -> "${authorName?.let { "${it}さん" } ?: "つながっている方"}が新しい近況を投稿しました。"
    }
