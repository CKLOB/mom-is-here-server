package com.cklob.momishere.domain.share

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShareSupportTest {
    @Test
    fun `글쓴이 본인은 항상 볼 수 있다`() {
        assertTrue(canView(viewerMemberId = 1L, authorMemberId = 1L, targetMemberIds = emptyList()))
    }

    @Test
    fun `공개 대상에 들어 있으면 볼 수 있다`() {
        assertTrue(canView(viewerMemberId = 2L, authorMemberId = 1L, targetMemberIds = listOf(2L, 3L)))
    }

    @Test
    fun `공개 대상이 아니면 볼 수 없다`() {
        assertFalse(canView(viewerMemberId = 4L, authorMemberId = 1L, targetMemberIds = listOf(2L, 3L)))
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
}
