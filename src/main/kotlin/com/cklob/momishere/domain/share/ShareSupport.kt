package com.cklob.momishere.domain.share

const val MAX_IMAGE_BYTES = 5 * 1024 * 1024

/** 글쓴이 본인이거나 공개 대상에 들어 있어야 볼 수 있다. */
fun canView(
    viewerMemberId: Long,
    authorMemberId: Long,
    targetMemberIds: Collection<Long>,
): Boolean = viewerMemberId == authorMemberId || viewerMemberId in targetMemberIds

/** 아직 연결되지 않은 대상만 남긴다. 비어 있으면 전부 연결된 사람이다. */
fun findUnconnectedTargets(
    targetMemberIds: Collection<Long>,
    connectedMemberIds: Collection<Long>,
): List<Long> = targetMemberIds.filterNot { it in connectedMemberIds }

fun isImageTooLarge(sizeBytes: Int): Boolean = sizeBytes > MAX_IMAGE_BYTES
