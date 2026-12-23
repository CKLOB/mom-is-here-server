package com.cklob.momishere.domain.share

import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.RelationType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShareSupportTest {
    @Test
    fun `글쓴이 본인은 항상 볼 수 있다`() {
        assertTrue(canView(viewerMemberId = 1L, authorMemberId = 1L, targetMemberIds = emptyList(), sharingAuthorIds = emptyList()))
    }

    @Test
    fun `공개 대상이고 글쓴이와 일상 공유 중이면 볼 수 있다`() {
        assertTrue(canView(viewerMemberId = 2L, authorMemberId = 1L, targetMemberIds = listOf(2L, 3L), sharingAuthorIds = listOf(1L)))
    }

    @Test
    fun `공개 대상이 아니면 볼 수 없다`() {
        assertFalse(canView(viewerMemberId = 4L, authorMemberId = 1L, targetMemberIds = listOf(2L, 3L), sharingAuthorIds = listOf(1L)))
    }

    @Test
    fun `공개 대상이어도 글쓴이와 연결을 끊었거나 일상 공유를 껐으면 볼 수 없다`() {
        assertFalse(canView(viewerMemberId = 2L, authorMemberId = 1L, targetMemberIds = listOf(2L), sharingAuthorIds = emptyList()))
    }

    @Test
    fun `올릴 때는 내 값을 받을 때는 상대 값을 본다`() {
        fun connection(
            counterpartId: Long,
            mine: Boolean,
            theirs: Boolean,
        ) = ConnectionResDto(counterpartId, counterpartId, RelationType.SIBLING, mine, counterpartSharesDaily = theirs)
        val connections = listOf(connection(2L, mine = true, theirs = false), connection(3L, mine = false, theirs = true))

        assertEquals(listOf(2L), shareableMemberIdsOf(connections))
        assertEquals(listOf(3L), sharingAuthorIdsOf(connections))
    }

    @Test
    fun `모두 연결되어 있으면 연결되지 않은 대상이 없다`() {
        assertTrue(findUnconnectedTargets(listOf(2L, 3L), connectedMemberIds = listOf(2L, 3L, 4L)).isEmpty())
    }

    @Test
    fun `연결되지 않은 대상만 추려낸다`() {
        val unconnected = findUnconnectedTargets(listOf(2L, 3L, 5L), connectedMemberIds = listOf(2L, 3L))

        assertTrue(unconnected == listOf(5L))
    }

    @Test
    fun `5MB 이하면 너무 크지 않다`() {
        assertFalse(isImageTooLarge(MAX_IMAGE_BYTES))
    }

    @Test
    fun `5MB를 넘으면 너무 크다`() {
        assertTrue(isImageTooLarge(MAX_IMAGE_BYTES + 1))
    }

    @Test
    fun `허용한 이미지 타입은 소문자로 정규화해 돌려준다`() {
        assertEquals("image/jpeg", toAllowedImageType("IMAGE/JPEG; charset=binary"))
        assertEquals("image/png", toAllowedImageType("image/png"))
    }

    @Test
    fun `이미지가 아니거나 스크립트를 담을 수 있는 타입은 거부한다`() {
        assertNull(toAllowedImageType("text/html"))
        assertNull(toAllowedImageType("image/svg+xml"))
        assertNull(toAllowedImageType("application/octet-stream"))
    }

    @Test
    fun `연결을 끊은 두 사람 사이에 오간 공개 대상만 고른다`() {
        val authorIdByPostId = mapOf(10L to 1L, 20L to 2L, 30L to 3L)
        val targets =
            listOf(
                SharedPostTarget(postId = 10L, targetMemberId = 2L, id = 1L),
                SharedPostTarget(postId = 20L, targetMemberId = 1L, id = 2L),
                SharedPostTarget(postId = 10L, targetMemberId = 3L, id = 3L),
                SharedPostTarget(postId = 30L, targetMemberId = 2L, id = 4L),
            )

        val between = targetsBetween(targets, authorIdByPostId, memberA = 1L, memberB = 2L)

        assertEquals(listOf(1L, 2L), between.map { it.id })
    }
}
